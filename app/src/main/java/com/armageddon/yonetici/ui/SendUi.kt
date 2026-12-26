package com.armageddon.yonetici.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.FileOps
import com.armageddon.yonetici.ops.Receiver
import com.armageddon.yonetici.ops.TvDevice
import com.armageddon.yonetici.ops.TvFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SendScreen(vm: Vm, items: List<FileItem>) {
    val finder = remember { TvFinder(vm.app) }
    val found by finder.found.collectAsState()
    DisposableEffect(Unit) { finder.start(); onDispose { finder.stop() } }
    val total by produceState(-1L, items) { value = withContext(Dispatchers.IO) { items.sumOf { FileOps.sizeOf(it.file) } } }
    val busy by vm.ops.state.collectAsState()
    SendContent(items.size, total, found, busy != null, { vm.back() }) { h, p, c, wrong -> vm.sendToTv(items, h, p, c, wrong) }
}

@Composable
fun SendContent(count: Int, total: Long, found: List<TvDevice>, busy: Boolean, onBack: () -> Unit, onSend: (String, Int, String, () -> Unit) -> Unit) {
    var pick by remember { mutableStateOf<TvDevice?>(null) }
    var manual by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    // Tek TV bulunduysa seçmeye gerek kalmasın.
    LaunchedEffect(found) { if (!manual && (pick == null || found.none { it.name == pick?.name })) pick = found.firstOrNull() }
    val host = address.trim().substringBefore(':'); val port = address.trim().substringAfter(':', "").toIntOrNull() ?: Receiver.PORT
    val ready = !busy && code.length == 6 && (if (manual) host.isNotEmpty() && host.all { it.isLetterOrDigit() || it in ".-" } else pick != null)
    val go = { if (ready) { wrong = false; if (manual) onSend(host, port, code) { wrong = true; code = "" } else pick!!.let { onSend(it.host, it.port, code) { wrong = true; code = "" } } } }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(stringResource(R.string.send_to_tv), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(pluralStringResource(R.plurals.items, count, count) + if (total >= 0) ", " + size(total) else "", Modifier.padding(horizontal = 4.dp), color = ak.dim, fontSize = 15.sp)
            Text(stringResource(R.string.send_steps), Modifier.padding(horizontal = 4.dp, vertical = 12.dp), color = ak.text, fontSize = 16.sp, lineHeight = 23.sp)
            found.forEach { d -> Target(Icons.Outlined.Tv, d.name, d.host, !manual && pick == d) { manual = false; pick = d } }
            if (found.isEmpty()) Row(Modifier.padding(horizontal = 4.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(stringResource(R.string.looking_for_tv), Modifier.padding(start = 14.dp), color = ak.dim, fontSize = 15.sp) }
            Target(Icons.Outlined.Keyboard, stringResource(R.string.type_address), stringResource(R.string.type_address_sub), manual) { manual = true }
            if (manual) OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().padding(top = 4.dp), label = { Text(stringResource(R.string.host)) }, singleLine = true, shape = RoundedCornerShape(14.dp), textStyle = TextStyle(ak.text, 17.sp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false))
            Text(stringResource(R.string.code_on_tv), Modifier.padding(start = 4.dp, top = 22.dp, bottom = 6.dp), color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(code, { v -> code = v.filter { it in '0'..'9' }.take(6); wrong = false }, Modifier.fillMaxWidth(), singleLine = true, isError = wrong, supportingText = if (wrong) ({ Text(stringResource(R.string.err_code), fontSize = 14.sp) }) else null,
                shape = RoundedCornerShape(14.dp), textStyle = TextStyle(ak.text, 28.sp, FontWeight.SemiBold, letterSpacing = 8.sp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { go() }))
        }
        Box(Modifier.fillMaxWidth().background(ak.card).navigationBarsPadding().padding(16.dp)) { MainBtn(stringResource(R.string.send), go, Modifier.fillMaxWidth().heightIn(min = 54.dp), ready) }
    }
}

@Composable
private fun Target(icon: ImageVector, name: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val s = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(s).background(if (on) ak.blue.copy(alpha = .16f) else ak.card).border(2.dp, if (on) ak.blue else ak.line, s).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 66.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(26.dp), tint = ak.blueText)
        Column(Modifier.padding(start = 16.dp)) { Text(name, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium); Text(sub, Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp) }
    }
}
