package com.armageddon.yonetici.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.key
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Conflict
import com.armageddon.yonetici.data.FileOps
import com.armageddon.yonetici.data.Sort
import com.armageddon.yonetici.data.SortBy
import com.armageddon.yonetici.data.XIAOMI_GALLERY
import com.armageddon.yonetici.data.extOf
import com.armageddon.yonetici.data.hiddenByXiaomi
import com.armageddon.yonetici.data.isValidName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun TextBtn(text: String, onClick: () -> Unit, color: Color = ak.blueText, modifier: Modifier = Modifier) = TextButton(onClick, modifier.heightIn(min = 48.dp).tvRing(CircleShape)) { Text(text, color = color, fontSize = 16.sp) }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MainBtn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    // TV'de odağı beyaz çerçeve gösterir; üstüne renk binerse yazı okunmaz.
    val rip = androidx.compose.material3.LocalRippleConfiguration
    androidx.compose.runtime.CompositionLocalProvider(rip provides if (LocalTv.current) null else rip.current) {
        Button(onClick, modifier.heightIn(min = 48.dp).tvRing(RoundedCornerShape(14.dp)), enabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = if (danger) Color(0xFFC9362B) else ak.blue, contentColor = Color.White)) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
fun Box2(title: String, onClose: () -> Unit, ok: @Composable () -> Unit, cancel: Boolean = true, keep: Boolean = false, first: Boolean = keep, focusCancel: Boolean = false, body: @Composable ColumnScope.() -> Unit) {
    // Formdan aşağı inen odak "İptal"e değil önce asıl düğmeye gelsin; yanlış basınca yazılanlar gitmesin.
    val okF = remember { FocusRequester() }
    val cancelF = remember { FocusRequester() }
    val tv = LocalTv.current
    // On TV, keep destructive confirmations in the same focus tree as the player/browser.
    // A separate platform dialog window can lose directional focus on some TV builds.
    if (tv && focusCancel && cancel) {
        BackHandler { onClose() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .68f))
                .pointerInput(Unit) { detectTapGestures { /* outside taps are blocked */ } })
            androidx.compose.material3.Surface(
                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(18.dp)
                    .focusProperties { onExit = { cancelFocusChange() } }.focusGroup(),
                shape = RoundedCornerShape(22.dp), color = ak.card, contentColor = ak.text
            ) {
                Column(Modifier.padding(22.dp)) {
                    Text(title, color = ak.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 12.dp))
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), content = body)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically) {
                        TextBtn(stringResource(R.string.cancel), onClose, modifier = Modifier.focusRequester(cancelF))
                        Box(Modifier.padding(start = 10.dp).focusRequester(okF)) { ok() }
                    }
                }
            }
            LaunchedEffect(Unit) {
                repeat(12) {
                    kotlinx.coroutines.delay(60)
                    if (runCatching { cancelF.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                }
            }
        }
        return
    }
    val down = if (first && LocalTv.current) Modifier.focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Down) runCatching { okF.requestFocus() } } }.focusGroup() else Modifier
    AlertDialog(
        onClose, { Box(Modifier.focusRequester(okF)) { ok() } }, dismissButton = if (cancel) ({
            TextBtn(stringResource(R.string.cancel), onClose, modifier = Modifier.focusRequester(cancelF))
            // A new destructive confirmation starts on Cancel, not on its destructive action.
            if (tv && focusCancel) LaunchedEffect(Unit) {
                repeat(8) {
                    kotlinx.coroutines.delay(80)
                    if (runCatching { cancelF.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                }
            }
        }) else null,
        title = { Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }, text = { Column(down.verticalScroll(rememberScrollState()), content = body) },
        shape = RoundedCornerShape(22.dp), containerColor = ak.card, titleContentColor = ak.text, textContentColor = ak.dim,
        // Doldurulan form, dışarı yanlışlıkla dokununca kapanmasın.
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = !keep),
    )
}

@Composable
fun NameDialog(title: String, initial: String, selectBase: Boolean, okText: String, dir: File?, onClose: () -> Unit, taken: Set<String> = emptySet(), onOk: (String) -> Unit) {
    val end = if (selectBase && initial.lastIndexOf('.') > 0) initial.lastIndexOf('.') else initial.length
    var v by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, end))) }
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    val name = v.text.trim()
    val error = when {
        name.isEmpty() -> null
        !isValidName(name) -> stringResource(R.string.bad_name)
        name != initial && name in taken -> stringResource(R.string.err_exists)
        dir != null && !name.equals(initial, true) && File(dir, name).exists() -> stringResource(R.string.err_exists)
        else -> null
    }
    val ok = name.isNotEmpty() && error == null
    val go = { if (ok) { onClose(); if (name != initial || dir == null) onOk(name) } }
    Box2(title, onClose, { MainBtn(okText, go, enabled = ok) }, first = true) {
        OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth().tvEdit().focusRequester(f), singleLine = true, isError = error != null, supportingText = error?.let { { Text(it, fontSize = 14.sp) } },
            textStyle = TextStyle(ak.text, 17.sp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { go() }))
    }
}

@Composable
internal fun Line(k: String, v: String) = Column(Modifier.padding(vertical = 6.dp)) { Text(k, color = ak.dim, fontSize = 14.sp); Text(v, color = ak.text, fontSize = 16.sp) }

@Composable
fun <T> Choice(title: String, options: List<Pair<T, String>>, current: T, onClose: () -> Unit, onPick: (T) -> Unit) = Box2(title, onClose, {}, true) {
    options.forEach { (o, l) ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).selectable(o == current, role = Role.RadioButton) { onPick(o); onClose() }.heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(o == current, null, Modifier.padding(horizontal = 10.dp)); Text(l, color = ak.text, fontSize = 16.sp)
        }
    }
}

@Composable
fun sortName(s: Sort) = stringResource(when (s.by) {
    SortBy.NAME -> if (s.descending) R.string.sort_za else R.string.sort_az
    SortBy.DATE -> if (s.descending) R.string.sort_newest else R.string.sort_oldest
    SortBy.SIZE -> if (s.descending) R.string.sort_largest else R.string.sort_smallest
    SortBy.TYPE -> R.string.sort_type
})

@Composable
fun SortDialog(vm: Vm, onClose: () -> Unit) {
    val s by vm.prefs.state.collectAsState()
    val all = listOf(Sort(SortBy.NAME), Sort(SortBy.NAME, true), Sort(SortBy.DATE, true), Sort(SortBy.DATE), Sort(SortBy.SIZE, true), Sort(SortBy.SIZE), Sort(SortBy.TYPE))
    Choice(stringResource(R.string.sort), all.map { it to sortName(it) }, s.sort, onClose) { o -> vm.prefs.update { it.copy(sort = o) } }
}

@Composable
private fun CannotOpen(vm: Vm, d: Dialog.CannotOpen, close: () -> Unit) {
    val c = androidx.compose.ui.platform.LocalContext.current
    val gallery = remember { c.packageManager.getLaunchIntentForPackage(XIAOMI_GALLERY) }
    val x = hiddenByXiaomi(d.name)
    val title = if (!x) stringResource(R.string.cannot_open_here) else stringResource(if (extOf(d.name) == "lsav") R.string.xiaomi_video else R.string.xiaomi_photo)
    Box2(title, close, {
        if (d.vault != null) MainBtn(stringResource(R.string.take_out), { close(); vm.fromVault(listOf(d.vault)) })
        else if (gallery != null) MainBtn(stringResource(R.string.open_gallery), { close(); runCatching { c.startActivity(gallery) } })
        else MainBtn(stringResource(R.string.ok), close)
    }, cancel = d.vault != null || gallery != null) {
        Text(d.name, Modifier.padding(bottom = 10.dp), color = ak.text, fontSize = 15.sp, maxLines = 2)
        if (!x) Text(stringResource(R.string.cannot_open_here_sub), fontSize = 16.sp, lineHeight = 22.sp)
        else {
            Text(stringResource(R.string.xiaomi_why), fontSize = 16.sp, lineHeight = 22.sp)
            Text(stringResource(R.string.xiaomi_how), Modifier.padding(vertical = 12.dp), color = ak.text, fontSize = 16.sp, lineHeight = 24.sp)
            Text(stringResource(if (d.vault != null) R.string.xiaomi_in_vault else R.string.xiaomi_keep), fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
}

@Composable
fun Dialogs(vm: Vm) {
    val close = { vm.dialog = null }
    when (val d = vm.dialog) {
        null -> {}
        is Dialog.Checksum -> ChecksumDialog(d.file, close)
        Dialog.PdfTools -> PdfToolsDialog(onClose = close)
        is Dialog.Rename -> NameDialog(stringResource(R.string.rename), d.item.name, !d.item.isDir, stringResource(R.string.save), d.item.file.parentFile, close) { vm.rename(d.item, it) }
        is Dialog.NewFolder -> NameDialog(stringResource(R.string.new_folder), "", false, stringResource(R.string.create), File(d.dir), close) { vm.create(d.dir, it, true) }
        is Dialog.NewFile -> NameDialog(stringResource(R.string.new_file), stringResource(R.string.new_file_name), true, stringResource(R.string.create), File(d.dir), close) { vm.create(d.dir, it, false) }
        is Dialog.Compress -> NameDialog(stringResource(R.string.zip_name), (if (d.items.size == 1) d.items[0].file.nameWithoutExtension else d.items[0].file.parentFile?.name ?: "arsiv") + ".zip", true, stringResource(R.string.compress), null, close) { vm.compress(d.items, it) }
        is Dialog.Extract -> ExtractSheet(vm, d, close)
        is Dialog.Details -> {
            val total by produceState(-1L, d) { value = withContext(Dispatchers.IO) { d.items.sumOf { FileOps.sizeOf(it.file) } } }
            val one = d.items.singleOrNull()
            Box2(stringResource(R.string.details), close, { MainBtn(stringResource(R.string.ok), close) }, false) {
                if (one != null) { Line(stringResource(R.string.d_name), one.name); Line(stringResource(R.string.d_place), one.file.parent.orEmpty()) }
                else Line(stringResource(R.string.d_count), d.items.size.toString())
                Line(stringResource(R.string.d_size), if (total < 0) stringResource(R.string.calculating) else size(total))
                if (one != null) Line(stringResource(R.string.d_date), java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.LONG, java.text.DateFormat.SHORT, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(one.modified))
            }
        }
        is Dialog.Conflicts -> ConflictBox(d, close) { close(); vm.transfer(d, it) }
        is Dialog.Confirm -> Box2(stringResource(d.title), close, { MainBtn(stringResource(d.ok), { close(); d.action() }, danger = d.danger) }, focusCancel = d.danger) { Text(d.text, fontSize = 16.sp) }
        is Dialog.Delete -> key(d) {
            DeleteBox(d.files.size, d.files.singleOrNull()?.name, close) { forever ->
                if (vm.dialog === d) {
                    close()
                    if (forever) vm.erase(d.files) else vm.toTrash(d.files)
                }
            }
        }
        is Dialog.CannotOpen -> CannotOpen(vm, d, close)
        Dialog.SortMenu -> SortDialog(vm, close)
        is Dialog.Place -> Choice(stringResource(d.title), (d.options + if (d.current.isNotEmpty() && d.options.none { it.first == d.current }) listOf(d.current to vm.placeName(d.current)) else emptyList()) + ("" to stringResource(R.string.choose_folder)), d.current.ifEmpty { " " }, close) { d.pick(it) }
        is Dialog.Install -> InstallBox(vm, d.file, close)
    }
}

/** "Silerken sor" açıkken: varsayılan çöp kutusu, işaretlenirse kalıcı. */
@Composable
fun DeleteBox(count: Int, name: String?, onClose: () -> Unit, onOk: (Boolean) -> Unit) {
    var forever by remember { mutableStateOf(false) }
    Box2(pluralStringResource(R.plurals.delete_ask, count, count), onClose, { MainBtn(stringResource(if (forever) R.string.delete_forever else R.string.delete), { onOk(forever) }, danger = true) }, focusCancel = true) {
        if (name != null) Text(name, Modifier.padding(bottom = 8.dp), color = ak.text, fontSize = 16.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
        Text(stringResource(if (forever) R.string.delete_no_undo else R.string.delete_to_trash), fontSize = 15.sp, lineHeight = 21.sp)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).toggleable(value = forever, role = Role.Checkbox, onValueChange = { forever = it }).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(forever, null, Modifier.padding(end = 12.dp)); Text(stringResource(R.string.delete_forever), color = ak.text, fontSize = 16.sp)
        }
    }
}
