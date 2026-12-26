package com.armageddon.yonetici.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.PinResult
import com.armageddon.yonetici.data.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val PIN_MIN = 4
const val PIN_MAX = 12

@Composable
fun PinPad(pin: String, title: String, message: String?, busy: Boolean, enabled: Boolean, onPin: (String) -> Unit, onDone: () -> Unit, onFinger: (() -> Unit)?, big: Boolean = true) {
    Column(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        // Kumandanın ve klavyenin rakam tuşları
        val d = (e.key.nativeKeyCode - android.view.KeyEvent.KEYCODE_0).takeIf { it in 0..9 } ?: (e.key.nativeKeyCode - android.view.KeyEvent.KEYCODE_NUMPAD_0).takeIf { it in 0..9 }
        if (d == null || !enabled || busy) false else { if (e.type == KeyEventType.KeyDown && pin.length < PIN_MAX) onPin(pin + d); true }
    }.verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 32.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (big) Icon(Icons.Rounded.Lock, null, Modifier.size(52.dp), tint = ak.blue)
        Text(title, Modifier.padding(top = 10.dp), color = ak.text, fontSize = 17.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
        if (onFinger != null) {
            Box(Modifier.padding(top = 20.dp).size(112.dp).clip(CircleShape).border(1.dp, ak.line, CircleShape).clickable(role = Role.Button, onClick = onFinger), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Fingerprint, stringResource(R.string.use_finger), Modifier.size(78.dp), tint = ak.blue)
            }
            Text(stringResource(R.string.touch_finger), Modifier.padding(top = 10.dp), color = ak.text, fontSize = 16.sp)
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f), color = ak.line); Text(stringResource(R.string.or), Modifier.padding(horizontal = 14.dp), color = ak.dim, fontSize = 14.sp); HorizontalDivider(Modifier.weight(1f), color = ak.line)
            }
        }
        val count = stringResource(R.string.pin_digits, pin.length)
        Row(Modifier.padding(top = 16.dp).height(16.dp).semantics { contentDescription = count }, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(maxOf(pin.length, PIN_MIN)) { Box(Modifier.size(12.dp).clip(CircleShape).background(if (it < pin.length) ak.blue else ak.track)) }
        }
        Text(message.orEmpty(), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = if (ak.dark) Color(0xFFFF8A80) else Color(0xFFB3261E), fontSize = 14.sp, lineHeight = 18.sp, minLines = 1, textAlign = TextAlign.Center)
        val del = stringResource(R.string.delete_digit)
        val ok = stringResource(R.string.ok)
        listOf("123", "456", "789", "x0<").forEach { row ->
            Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                row.forEach { ch ->
                    val can = enabled && !busy && when (ch) { 'x' -> pin.length >= PIN_MIN; '<' -> pin.isNotEmpty(); else -> pin.length < PIN_MAX }
                    Box(Modifier.size(62.dp).clip(CircleShape).background(if (ch == 'x' && can) ak.blue else if (ch.isDigit()) ak.card else Color.Transparent).clickable(can, role = Role.Button) { when (ch) { 'x' -> onDone(); '<' -> onPin(pin.dropLast(1)); else -> onPin(pin + ch) } }, contentAlignment = Alignment.Center) {
                        when (ch) {
                            'x' -> if (busy) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp) else Icon(Icons.Rounded.Check, ok, tint = if (can) Color.White else ak.dim)
                            '<' -> Icon(Icons.AutoMirrored.Outlined.Backspace, del, tint = if (can) ak.text else ak.dim)
                            else -> Text("$ch", color = ak.text, fontSize = 25.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Yeni PIN: bir kez yaz, bir kez doğrula. */
@Composable
fun NewPin(intro: String, onPin: suspend (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val mismatch = stringResource(R.string.pin_mismatch)
    PinPad(pin, if (first == null) intro else stringResource(R.string.pin_again), msg, busy, true, { pin = it; msg = null }, {
        if (first == null) { first = pin; pin = "" }
        else if (first != pin) { first = null; pin = ""; msg = mismatch }
        else { busy = true; scope.launch { onPin(pin); busy = false } }
    }, null)
}

@Composable
fun VaultScreen(vm: Vm) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    when {
        !vm.vault.exists -> NewPin(stringResource(R.string.vault_setup)) { p -> withContext(Dispatchers.Default) { vm.vault.create(p) }; vm.vaultOpen = true }
        !vm.vaultOpen -> {
            var pin by remember { mutableStateOf("") }
            var msg by remember { mutableStateOf<String?>(null) }
            var busy by remember { mutableStateOf(false) }
            var wait by remember { mutableIntStateOf(0) }
            var bio by remember { mutableStateOf(vm.vault.hasBiometric && Bio.canStrong(c)) }
            LaunchedEffect(wait > 0) { while (wait > 0) { delay(1000); wait-- } }
            val title = stringResource(R.string.vault_title); val cancel = stringResource(R.string.use_pin); val changed = stringResource(R.string.finger_changed)
            val finger = {
                val ci = vm.vault.bioUnlockCipher()
                if (ci == null) { bio = false; msg = changed } else Bio.crypto(c, title, cancel, ci) { ok -> runCatching { vm.vault.bioUnlock(ok); vm.vaultOpen = true } }
            }
            LaunchedEffect(Unit) { if (bio) finger() }
            PinPad(pin, stringResource(R.string.vault_intro), if (wait > 0) stringResource(R.string.pin_wait, wait) else msg, busy, wait == 0, { pin = it; msg = null }, {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.Default) { runCatching { vm.vault.unlock(pin) }.getOrNull() }
                    busy = false; pin = ""
                    when (r) {
                        PinResult.Ok -> vm.vaultOpen = true
                        is PinResult.Wrong -> msg = vm.app.loc.resources.getQuantityString(R.plurals.pin_wrong, r.left, r.left)
                        is PinResult.Locked -> wait = r.seconds
                        null -> msg = vm.app.loc.getString(R.string.vault_broken)
                    }
                }
            }, if (bio) finger else null)
        }
        else -> VaultList(vm)
    }
}

@Composable
private fun VaultList(vm: Vm) {
    val version by vm.ops.version.collectAsState()
    val list by produceState<List<VaultItem>?>(null, version) { value = withContext(Dispatchers.IO) { runCatching { vm.vault.list() }.getOrDefault(emptyList()) } }
    val pick = remember { mutableStateMapOf<String, VaultItem>() }
    if (vm.pendingVault.isNotEmpty()) {
        val n = vm.pendingVault.size
        Box2(stringResource(R.string.move_to_vault), { vm.pendingVault = emptyList() }, { MainBtn(stringResource(R.string.move), { vm.confirmVault() }) }) {
            Text(pluralStringResource(R.plurals.vault_confirm, n, n), fontSize = 16.sp)
            Text(stringResource(R.string.vault_warning), Modifier.padding(top = 12.dp), fontSize = 15.sp)
            if (vm.pendingVault.any { com.armageddon.yonetici.data.hiddenByXiaomi(it.name) }) Text(stringResource(R.string.xiaomi_vault_warning), Modifier.padding(top = 12.dp), color = ak.text, fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (pick.isEmpty()) stringResource(R.string.tab_vault) else stringResource(R.string.n_selected, pick.size), null) {
            if (pick.isNotEmpty()) TextBtn(stringResource(R.string.select_none), { pick.clear() })
            else Ic(Icons.Rounded.LockOpen, stringResource(R.string.lock_vault), { vm.lockVault() })
        }
        val l = list
        Box(Modifier.weight(1f)) {
            if (l != null && l.isEmpty()) Empty(Icons.Rounded.Lock, stringResource(R.string.vault_empty), stringResource(R.string.vault_empty_sub)) { MainBtn(stringResource(R.string.choose_files), { vm.openFolder(vm.internalRoot) }) }
            else LazyColumn(Modifier.fillMaxSize()) {
                items(l.orEmpty(), key = { it.id }) { v ->
                    val flip = { if (pick.remove(v.id) == null) pick[v.id] = v }
                    // Küçük resim gösterilmez: dosya şifreli durur.
                    VaultRow(v, pick.isNotEmpty(), v.id in pick, { if (pick.isNotEmpty()) flip() else vm.openVaultItem(v) }, flip)
                }
            }
        }
        if (pick.isNotEmpty()) Row(Modifier.fillMaxWidth().background(ak.bar).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val sel = pick.values.toList()
            MainBtn(stringResource(R.string.take_out), { pick.clear(); vm.fromVault(sel) }, Modifier.weight(1f))
            val text = pluralStringResource(R.plurals.delete_forever_text, sel.size, sel.size)
            MainBtn(stringResource(R.string.delete), { vm.dialog = Dialog.Confirm(R.string.delete_forever, text, R.string.delete, true) { pick.clear(); vm.vault.delete(sel); vm.ops.version.value++ } }, Modifier.weight(1f), danger = true)
        }
    }
}

@Composable
private fun VaultRow(v: VaultItem, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit) =
    FileRow(FileItem("", v.name, false, v.size, v.addedAt), selecting, selected, onClick, onLong, onLong)
