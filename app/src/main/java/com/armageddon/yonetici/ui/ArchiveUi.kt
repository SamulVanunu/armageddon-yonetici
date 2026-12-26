package com.armageddon.yonetici.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.ArcEntry
import com.armageddon.yonetici.data.ArcListing
import com.armageddon.yonetici.data.Archives
import com.armageddon.yonetici.data.PasswordNeeded
import com.armageddon.yonetici.data.WrongPassword
import com.armageddon.yonetici.data.foldText
import com.armageddon.yonetici.data.naturalCompare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator

/** Arşivdeki bir satır. Bazı arşivler klasörleri ayrıca yazmaz; dosya yollarından çıkarılır. */
data class ArcNode(val path: String, val name: String, val isDir: Boolean, val size: Long, val count: Int)

fun arcChildren(all: List<ArcEntry>, dir: String): List<ArcNode> {
    val pre = if (dir.isEmpty()) "" else "$dir/"
    val out = LinkedHashMap<String, ArcNode>()
    for (e in all) {
        if (!e.path.startsWith(pre) || e.path.length == pre.length) continue
        val rest = e.path.substring(pre.length)
        val cut = rest.indexOf('/')
        val name = if (cut < 0) rest else rest.substring(0, cut)
        val old = out[name]
        out[name] = if (cut < 0 && !e.isDir) ArcNode(e.path, name, false, e.size, 0)
        else ArcNode(pre + name, name, true, (old?.size ?: 0) + e.size, (old?.count ?: 0) + if (e.isDir) 0 else 1)
    }
    val c = Collator.getInstance()
    return out.values.sortedWith(compareByDescending<ArcNode> { it.isDir }.then { a, b -> naturalCompare(a.name, b.name, c) })
}

@Composable
fun ArchiveScreen(vm: Vm, path: String) {
    val f = remember(path) { File(path) }
    var listing by remember { mutableStateOf<ArcListing?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var dir by remember(path) { mutableStateOf(vm.arcPlace[path]?.first ?: "") }
    var askPw by remember { mutableStateOf<Boolean?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    var q by remember(path) { mutableStateOf(vm.arcPlace[path]?.second) }
    SideEffect { vm.arcPlace[path] = dir to q }
    val locked = listing?.encrypted == true && !Archives.noKey(f)
    val picks = remember { mutableStateMapOf<String, ArcNode>() }
    LaunchedEffect(path, tries) {
        error = null
        withContext(Dispatchers.IO) { runCatching { Archives.list(f, vm.archivePasswords[path]) } }.onSuccess { listing = it }.onFailure {
            when (it) { is PasswordNeeded -> askPw = false; is WrongPassword -> { vm.archivePasswords.remove(path); askPw = true }; else -> error = vm.ops.errorText(it) }
        }
    }
    val all = listing?.entries.orEmpty()
    val nodes = remember(listing, dir, q) {
        val t = q
        if (t.isNullOrBlank()) arcChildren(all, dir) else foldText(t.trim()).let { k -> all.filter { !it.isDir && foldText(it.name).contains(k) }.take(500).map { ArcNode(it.path, it.name, false, it.size, 0) } }
    }
    val files = remember(listing) { all.count { !it.isDir } }
    val bytes = remember(listing) { all.sumOf { it.size } }

    BackHandler { when { picks.isNotEmpty() -> picks.clear(); q != null -> q = null; dir.isNotEmpty() -> dir = dir.substringBeforeLast('/', ""); else -> vm.back() } }
    // Parola sorulurken açılmak istenen dosya; parola girilince kendiliğinden açılır.
    var wanted by remember { mutableStateOf<ArcNode?>(null) }
    fun peek(n: ArcNode) = vm.peek(path, n.path) { vm.archivePasswords.remove(path); wanted = n; askPw = true }
    val open: (ArcNode) -> Unit = { n ->
        if (n.isDir) { dir = n.path; q = null; picks.clear() }
        else if (locked && vm.archivePasswords[path] == null) { wanted = n; askPw = false }
        else peek(n)
    }
    askPw?.let { bad -> PasswordBox(bad, { askPw = null; wanted = null; if (listing == null) vm.back() }) { askPw = null; vm.archivePasswords[path] = it; if (listing == null) tries++ else wanted?.let { n -> wanted = null; peek(n) } } }

    Column(Modifier.fillMaxSize().imePadding()) {
        if (q != null) Row(Modifier.fillMaxWidth().padding(top = if (LocalTv.current) 22.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            TopSearch(q.orEmpty(), { q = it }) { q = null }
        } else TopBar(f.name, { vm.back() }) { if (listing != null) Ic(Icons.Rounded.Search, stringResource(R.string.search), { q = "" }) }
        val l = listing
        when {
            error != null -> Empty(Icons.Rounded.FolderOff, stringResource(R.string.archive_unreadable), error)
            l == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            files == 0 && all.isEmpty() -> Empty(Icons.Rounded.FolderOff, stringResource(R.string.empty_folder))
            else -> {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = if (LocalTv.current) 30.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val sc = rememberScrollState()
                    LaunchedEffect(dir, sc.maxValue) { sc.scrollTo(sc.maxValue) }
                    Row(Modifier.weight(1f).horizontalScroll(sc), verticalAlignment = Alignment.CenterVertically) {
                        val parts = dir.split('/').filter { it.isNotEmpty() }
                        Crumb(f.extension.uppercase(), parts.isEmpty()) { dir = ""; picks.clear() }
                        parts.forEachIndexed { i, p -> Text("›", color = ak.dim, fontSize = 18.sp); Crumb(p, i == parts.lastIndex) { dir = parts.take(i + 1).joinToString("/"); picks.clear() } }
                    }
                    val every = nodes.isNotEmpty() && nodes.all { it.path in picks }
                    TextBtn(stringResource(if (every) R.string.select_none else R.string.select_all), { if (every) picks.clear() else nodes.forEach { picks[it.path] = it } })
                }
                val first = remember { androidx.compose.ui.focus.FocusRequester() }
                val tv = LocalTv.current
                // Kumandada odak doğrudan ilk satıra gelsin.
                if (tv) LaunchedEffect(dir) { repeat(10) { kotlinx.coroutines.delay(60); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
                LazyColumn(Modifier.weight(1f)) {
                    items(nodes, key = { it.path }) { n ->
                        val on = n.path in picks
                        val flip = { if (picks.remove(n.path) == null) picks[n.path] = n }
                        ArcRow(n, on, if (n === nodes.first()) Modifier.focusRequester(first) else Modifier, { if (picks.isNotEmpty()) flip() else open(n) }, flip)
                    }
                }
                val count = if (picks.isEmpty()) files else picks.size
                val sum = if (picks.isEmpty()) bytes else picks.values.sumOf { it.size }
                Row(Modifier.fillMaxWidth().background(ak.card).navigationBarsPadding().padding(start = 18.dp, end = if (LocalTv.current) 34.dp else 16.dp, top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (picks.isEmpty()) pluralStringResource(R.plurals.zip_files, count, count) else stringResource(R.string.n_selected, count), color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        if (sum > 0) Text(size(sum), color = ak.dim, fontSize = 14.sp)
                    }
                    MainBtn(stringResource(if (picks.isEmpty()) R.string.extract_all else R.string.extract), {
                        vm.dialog = Dialog.Extract(path, picks.keys.toSet(), if (picks.isEmpty() || !q.isNullOrBlank()) "" else dir, sum, locked, vm.archivePasswords[path].orEmpty())
                        picks.clear()
                    })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArcRow(n: ArcNode, on: Boolean, m: Modifier, onClick: () -> Unit, onFlip: () -> Unit) {
    val label = stringResource(R.string.select_item, n.name)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 1.dp).clip(RoundedCornerShape(12.dp)).background(if (on) ak.cardHi else Color.Transparent)
            .then(m).combinedClickable(onLongClick = onFlip, onClick = onClick).heightIn(min = 66.dp).padding(start = 14.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FileIcon(n.name, n.isDir, null, 44.dp)
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text(n.name, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(if (n.isDir) pluralStringResource(R.plurals.files_n, n.count, n.count) else if (n.size > 0) size(n.size) else "", Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, maxLines = 1)
        }
        Box(Modifier.size(48.dp).toggleable(on, role = Role.Checkbox) { onFlip() }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) { SelectDot(on) }
    }
}

@Composable
private fun TopSearch(q: String, onQ: (String) -> Unit, onClose: () -> Unit) {
    val f = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(q, onQ, Modifier.weight(1f).tvEdit().focusRequester(f), placeholder = { Text(stringResource(R.string.search_in_archive)) }, singleLine = true, shape = RoundedCornerShape(26.dp), textStyle = TextStyle(ak.text, 17.sp))
        Ic(Icons.Rounded.Close, stringResource(R.string.clear), onClose)
    }
}

@Composable
private fun PasswordField(v: String, bad: Boolean, onV: (String) -> Unit, onDone: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(v, onV, Modifier.fillMaxWidth().tvEdit(), label = { Text(stringResource(R.string.password)) }, singleLine = true, isError = bad, supportingText = if (bad) ({ Text(stringResource(R.string.wrong_password), fontSize = 14.sp) }) else null,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), textStyle = TextStyle(ak.text, 17.sp),
        trailingIcon = { Ic(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, stringResource(if (show) R.string.hide_password else R.string.show_password), { show = !show }, ak.dim) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onDone = { onDone() }))
}

@Composable
private fun PasswordBox(bad: Boolean, onClose: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf("") }
    Box2(stringResource(R.string.archive_locked), onClose, { MainBtn(stringResource(R.string.ok), { onOk(v) }, enabled = v.isNotEmpty()) }, first = true) { PasswordField(v, bad && v.isEmpty(), { v = it }) { if (v.isNotEmpty()) onOk(v) } }
}

@Composable
fun ExtractSheet(vm: Vm, d: Dialog.Extract, onClose: () -> Unit) {
    val f = File(d.file)
    val parent = f.parentFile!!
    val folder = f.name.substringBeforeLast('.').removeSuffix(".tar")
    var at by remember { mutableIntStateOf(1) }
    var pw by remember { mutableStateOf(d.password) }
    val ask = d.locked && d.password.isEmpty()
    val go = {
        val job = ExtractJob(d.file, d.picks, d.base, pw)
        onClose()
        when (at) { 0 -> vm.extract(job, parent, null); 1 -> vm.extract(job, parent, folder); else -> { vm.clip = null; vm.extractJob = job; vm.openFolder(parent.path) } }
    }
    val okBtn = remember { androidx.compose.ui.focus.FocusRequester() }
    if (LocalTv.current && !ask) LaunchedEffect(Unit) { repeat(10) { kotlinx.coroutines.delay(60); if (runCatching { okBtn.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    SheetBox(onClose) {
        Text(stringResource(R.string.extract_where), Modifier.padding(horizontal = 6.dp), color = ak.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
        if (d.bytes >= 0) Text((if (d.picks.isEmpty()) stringResource(R.string.whole_archive) else pluralStringResource(R.plurals.picked, d.picks.size, d.picks.size)) + if (d.bytes > 0) ", " + size(d.bytes) else "", Modifier.padding(start = 6.dp, top = 4.dp), color = ak.dim, fontSize = 15.sp)
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Place(Icons.Outlined.Download, stringResource(R.string.place_here), stringResource(R.string.place_here_sub, parent.name), at == 0) { at = 0 }
            Place(Icons.Outlined.CreateNewFolder, stringResource(R.string.place_new), parent.name + " › " + folder, at == 1) { at = 1 }
            Place(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.place_pick), stringResource(R.string.place_pick_sub), at == 2) { at = 2 }
        }
        if (ask) { Text(stringResource(R.string.archive_locked), Modifier.padding(start = 6.dp, top = 18.dp, bottom = 4.dp), color = ak.dim, fontSize = 15.sp); PasswordField(pw, d.bad && pw.isEmpty(), { pw = it }) { if (pw.isNotEmpty()) go() } }
        MainBtn(stringResource(if (at == 2) R.string.go_on else R.string.extract), go, Modifier.fillMaxWidth().padding(top = 18.dp).heightIn(min = 54.dp).focusRequester(okBtn), enabled = !ask || pw.isNotEmpty())
    }
}

@Composable
private fun Place(icon: ImageVector, name: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val s = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(s).background(if (on) ak.blue.copy(alpha = .16f) else ak.card).border(2.dp, if (on) ak.blue else ak.line, s).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(26.dp), tint = ak.blueText)
        Column(Modifier.padding(start = 16.dp)) { Text(name, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium); Text(sub, Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 18.sp) }
    }
}
