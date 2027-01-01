package com.armageddon.yonetici.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.*
import com.armageddon.yonetici.ops.Msg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private data class RenameInput(val numbering: Boolean, val prefix: String, val start: String, val digits: String, val find: String, val replacement: String)
private data class RenameSnapshot(val input: RenameInput, val rows: List<RenamePreview>)

@Composable
fun BatchRenameScreen(vm: Vm, selected: List<FileItem>, close: () -> Unit) {
    val files = remember(selected) { selected.map { it.file }.distinctBy { it.path }.sortedWith(compareBy<File> { it.name.lowercase(Locale.ROOT) }.thenBy { it.path }) }
    var numbering by rememberSaveable { mutableStateOf(true) }
    var prefix by rememberSaveable { mutableStateOf("File-") }
    var start by rememberSaveable { mutableStateOf("1") }
    var digits by rememberSaveable { mutableStateOf("3") }
    var find by rememberSaveable { mutableStateOf("") }
    var replacement by rememberSaveable { mutableStateOf("") }
    val input = RenameInput(numbering, prefix, start, digits, find, replacement)
    val valid = files.size in 2..200 && if (numbering) start.toIntOrNull()?.let { it in 0..999999999 } == true && digits.toIntOrNull()?.let { it in 1..9 } == true else find.isNotEmpty()
    val snapshot by produceState<RenameSnapshot?>(null, files, input) {
        value = null
        if (valid) value = withContext(Dispatchers.IO) {
            RenameSnapshot(input, if (numbering) BatchRename.numbering(files, prefix, start.toInt(), digits.toInt()) else BatchRename.replacement(files, find, replacement))
        }
    }
    val rows = snapshot?.takeIf { it.input == input }?.rows
    val canApply = rows != null && rows.all { it.problem == null } && rows.any { it.source.name != it.destination?.name }
    val previewHelp = stringResource(R.string.ft_batch_rename_help)
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.ft_batch_rename), close)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(previewHelp, fontSize = 14.sp)
            if (files.size !in 2..200) {
                Text(stringResource(R.string.ft_batch_limit), color = Danger, modifier = Modifier.padding(top = 12.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(numbering, { numbering = true }); Text(stringResource(R.string.ft_batch_number))
                    RadioButton(!numbering, { numbering = false }); Text(stringResource(R.string.ft_batch_replace))
                }
                if (numbering) {
                    OutlinedTextField(prefix, { prefix = it }, label = { Text(stringResource(R.string.ft_batch_prefix)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(start, { start = it }, label = { Text(stringResource(R.string.ft_batch_first)) }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                        OutlinedTextField(digits, { digits = it }, label = { Text(stringResource(R.string.ft_batch_digits)) }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    }
                } else {
                    OutlinedTextField(find, { find = it }, label = { Text(stringResource(R.string.ft_batch_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(replacement, { replacement = it }, label = { Text(stringResource(R.string.ft_batch_replace_with)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Text(stringResource(R.string.ft_batch_preview), color = ak.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                if (rows == null && valid) CircularProgressIndicator(modifier = Modifier.size(24.dp))
                rows?.forEach { row ->
                    Text(row.source.name, color = ak.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Text(row.destination?.name ?: "—", color = if (row.problem == null) ak.text else Danger, fontSize = 15.sp)
                    row.problem?.let {
                        Text(stringResource(when (it) {
                            RenameProblem.INVALID -> R.string.bad_name
                            RenameProblem.CONFLICT -> R.string.ft_batch_conflict
                            RenameProblem.UNAVAILABLE -> R.string.ft_batch_unavailable
                            RenameProblem.MIXED_FOLDER -> R.string.ft_batch_same_folder
                        }), color = Danger, fontSize = 13.sp)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            TextBtn(stringResource(R.string.cancel), close)
            MainBtn(stringResource(R.string.save), {
                val plan = rows ?: return@MainBtn
                vm.clearSelection(); close()
                vm.ops.run(R.string.op_renaming, { result: BatchRenameResult ->
                    result.moved.forEach { (old, new) -> vm.prefs.moved(old.path, new.path) }
                    Msg(vm.app.loc.getString(
                        when { result.cancelled -> R.string.ft_batch_cancelled; result.failed -> R.string.ft_batch_failed; else -> R.string.ft_batch_completed },
                        result.moved.size))
                }, history = HistoryKind.RENAME, historyStatus = { result ->
                    when {
                        result.cancelled -> HistoryStatus.CANCELLED
                        result.failed -> HistoryStatus.FAILED
                        else -> HistoryStatus.COMPLETED
                    }
                }) { p -> BatchRename.apply(plan, p) }
            }, enabled = canApply)
        }
    }
}

@Composable
fun ChecksumDialog(file: File, close: () -> Unit) {
    val context = LocalContext.current
    val result by produceState<Result<String>?>(null, file.path) {
        value = withContext(Dispatchers.IO) {
            try {
                val scope = coroutineContext
                Result.success(FileChecksum.sha256(file) { scope.ensureActive() })
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
    }
    var expected by rememberSaveable { mutableStateOf("") }
    val hash = result?.getOrNull()
    val normalized = FileChecksum.normalise(expected)
    Box2(stringResource(R.string.ft_checksum_title), close, {
        MainBtn(stringResource(R.string.copy), {
            hash?.let { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("SHA-256", it)) }
        }, enabled = hash != null)
    }) {
        Text(file.name, fontWeight = FontWeight.SemiBold, color = ak.text)
        when {
            result == null -> CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(28.dp))
            hash == null -> Text(stringResource(R.string.ft_checksum_failed), color = Danger, modifier = Modifier.padding(vertical = 10.dp))
            else -> SelectionContainer { Text(hash, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(vertical = 12.dp), color = ak.text) }
        }
        OutlinedTextField(expected, { if (it.length <= 100) expected = it }, label = { Text(stringResource(R.string.ft_checksum_expected)) }, modifier = Modifier.fillMaxWidth(), singleLine = true, isError = expected.isNotBlank() && normalized == null)
        if (expected.isNotBlank()) Text(stringResource(when {
            normalized == null -> R.string.ft_checksum_invalid
            hash == null -> R.string.ft_checksum_wait
            normalized == hash -> R.string.ft_checksum_match
            else -> R.string.ft_checksum_mismatch
        }), color = if (hash != null && normalized == hash) ak.text else Danger, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun OperationHistoryScreen(vm: Vm) {
    val entries by vm.ops.history.entries.collectAsState()
    LaunchedEffect(Unit) { vm.ops.history.refresh() }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.ft_operation_history), { vm.back() }) {
            if (entries.isNotEmpty()) TextBtn(stringResource(R.string.ft_history_clear), { confirm = true })
        }
        Text(stringResource(R.string.ft_history_privacy), color = ak.dim, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 14.sp)
        if (entries.isEmpty()) Text(stringResource(R.string.ft_history_empty), color = ak.dim, modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(entries) { entry ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ak.card).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(when (entry.kind) {
                            HistoryKind.COPY -> R.string.copy
                            HistoryKind.MOVE -> R.string.move
                            HistoryKind.DELETE -> R.string.delete
                            HistoryKind.RESTORE -> R.string.ft_history_restore
                            HistoryKind.RENAME -> R.string.rename
                        }), color = ak.text, fontWeight = FontWeight.SemiBold)
                        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.timestamp)), color = ak.dim, fontSize = 14.sp)
                    }
                    Text(stringResource(when (entry.status) {
                        HistoryStatus.COMPLETED -> R.string.ft_history_success
                        HistoryStatus.FAILED -> R.string.ft_history_failed
                        HistoryStatus.CANCELLED -> R.string.cancelled
                        HistoryStatus.PERMISSION -> R.string.ft_history_permission
                    }), color = if (entry.status == HistoryStatus.FAILED) Danger else ak.dim)
                }
            }
        }
    }
    if (confirm) Box2(stringResource(R.string.ft_history_clear), { confirm = false }, {
        MainBtn(stringResource(R.string.ft_history_clear), { vm.ops.history.clear(); confirm = false }, danger = true)
    }) { Text(stringResource(R.string.ft_history_clear_confirm)) }
}

internal fun paneDirectory(path: String, roots: List<String>): Boolean {
    val dir = File(path)
    return runCatching {
        val canonical = dir.canonicalFile
        dir.isDirectory && roots.any { root ->
            val base = File(root).canonicalFile
            val relative = canonical.path.removePrefix(base.path + "/")
            (canonical == base || canonical.path.startsWith(base.path + "/")) &&
                !relative.equals("Android/data", true) && !relative.startsWith("Android/data/", true) &&
                !relative.equals("Android/obb", true) && !relative.startsWith("Android/obb/", true)
        }
    }.getOrDefault(false)
}

@Composable
fun DualPaneScreen(vm: Vm, initial: String) {
    var left by rememberSaveable(initial) { mutableStateOf(initial) }
    var right by rememberSaveable(initial) { mutableStateOf(vm.internalRoot) }
    val roots = vm.roots.ifEmpty { listOf(vm.internalRoot) }
    val busy by vm.ops.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.ft_dual_pane), { vm.back() }) {
            if (vm.clip != null) TextBtn(stringResource(R.string.cancel), { vm.clip = null })
        }
        Text(stringResource(R.string.ft_dual_help), color = ak.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth >= 600.dp || LocalTv.current) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DualPane(vm, left, right, roots, busy != null, 1, { left = it }, Modifier.weight(1f))
                    DualPane(vm, right, left, roots, busy != null, 2, { right = it }, Modifier.weight(1f))
                }
            } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DualPane(vm, left, right, roots, busy != null, 1, { left = it }, Modifier.weight(1f))
                DualPane(vm, right, left, roots, busy != null, 2, { right = it }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DualPane(vm: Vm, path: String, other: String, roots: List<String>, busy: Boolean, panelNumber: Int, navigate: (String) -> Unit, modifier: Modifier) {
    val version by vm.ops.version.collectAsState()
    val prefs by vm.prefs.state.collectAsState()
    var selected by remember(path) { mutableStateOf<Set<String>>(emptySet()) }
    var disks by remember { mutableStateOf(false) }
    val loaded by produceState<Pair<String, List<FileItem>?>?>(null, path, version, prefs.showHidden, prefs.sort, roots) {
        value = path to withContext(Dispatchers.IO) {
            if (!paneDirectory(path, roots)) null else runCatching {
                File(path).listFiles()?.filter { !Trash.isManagedFolder(it.name) && (prefs.showHidden || !it.name.startsWith(".")) && !Files.isSymbolicLink(it.toPath()) }?.map { FileItem.from(it) }?.let { sortItems(it, prefs.sort) }
            }.getOrNull()
        }
    }
    val current = loaded?.takeIf { it.first == path }
    val files = current?.second.orEmpty()
    val chosen = files.filter { it.path in selected }
    val canTransfer = chosen.isNotEmpty() && !busy && vm.dialog == null && vm.clip == null
    val menu = LocalFileMenu.current
    fun move(cut: Boolean) {
        if (!canTransfer) return
        if (!paneDirectory(other, roots)) { vm.ops.say(vm.app.loc.getString(R.string.cannot_open_folder)); return }
        vm.clip = Clip(chosen.map { it.file }, cut)
        selected = emptySet()
        vm.paste(other)
    }
    val paneShape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxSize().padding(4.dp).clip(paneShape).background(ak.card)
        .border(1.dp, if (chosen.isNotEmpty()) ak.blue.copy(alpha = .65f) else ak.line, paneShape).padding(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(stringResource(R.string.fui2_pane_number, panelNumber), color = if (chosen.isNotEmpty()) ak.blueText else ak.dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(vm.placeName(path), color = ak.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.StartEllipsis)
            }
            Box {
                Ic(Icons.Outlined.Storage, stringResource(R.string.change_disk), { disks = true })
                DropdownMenu(disks, { disks = false }) { roots.forEach { root -> DropdownMenuItem(text = { Text(vm.placeName(root)) }, onClick = { disks = false; navigate(root) }) } }
            }
            val parent = File(path).parent
            val upAllowed = parent != null && roots.any { path.startsWith(it.trimEnd('/') + "/") }
            Ic(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.ft_dual_parent), { if (upAllowed && parent != null && paneDirectory(parent, roots)) navigate(parent) }, enabled = upAllowed)
        }
        HorizontalDivider(Modifier.padding(vertical = 3.dp), color = ak.line)
        if (current == null) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.fui2_files_loading), color = ak.dim, fontSize = 12.sp)
            }
        } else if (files.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(stringResource(if (current.second == null) R.string.cannot_open_folder else R.string.empty_folder), color = ak.dim, modifier = Modifier.padding(8.dp))
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(files, key = { it.path }) { item ->
                val checked = item.path in selected
                val rowShape = RoundedCornerShape(10.dp)
                Row(Modifier.fillMaxWidth().clip(rowShape).background(if (checked) ak.blue.copy(alpha = if (ak.dark) .19f else .11f) else Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
                    val selectionLabel = stringResource(R.string.ft_dual_select_file, item.name)
                    Checkbox(checked, { on -> selected = if (on) selected + item.path else selected - item.path }, modifier = Modifier.semantics { contentDescription = selectionLabel }, enabled = !busy)
                    Row(Modifier.weight(1f).tvRing(rowShape).clickable {
                        if (item.isDir) {
                            if (paneDirectory(item.path, roots)) navigate(item.path) else vm.ops.say(vm.app.loc.getString(R.string.cannot_open_folder))
                        } else menu.open(item, files)
                    }.padding(vertical = 8.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        FileIcon(item.name, item.isDir, item.path, 29.dp)
                        Text(item.name, Modifier.padding(start = 8.dp), color = ak.text, fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 3.dp), color = ak.line)
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.n_selected, chosen.size), fontSize = 13.sp, color = if (chosen.isNotEmpty()) ak.blueText else ak.dim, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (chosen.isNotEmpty() && !busy) Text(stringResource(R.string.select_none), color = ak.blueText, fontSize = 12.sp,
                modifier = Modifier.tvRing(RoundedCornerShape(8.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button) { selected = emptySet() }.heightIn(min = 48.dp).padding(horizontal = 7.dp, vertical = 12.dp))
        }
        Text(stringResource(R.string.fui2_pane_destination, vm.placeName(other)), fontSize = 11.sp, color = ak.dim, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        val buttonShape = RoundedCornerShape(12.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Button({ move(false) }, Modifier.weight(1f).tvRing(buttonShape), enabled = canTransfer, shape = buttonShape,
                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 7.dp)) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                Text(stringResource(R.string.ft_dual_copy), fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(start = 4.dp))
            }
            OutlinedButton({ move(true) }, Modifier.weight(1f).tvRing(buttonShape), enabled = canTransfer, shape = buttonShape,
                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 7.dp)) {
                Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null, Modifier.size(16.dp))
                Text(stringResource(R.string.ft_dual_move), fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}
