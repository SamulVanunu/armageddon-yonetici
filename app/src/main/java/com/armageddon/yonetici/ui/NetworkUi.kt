package com.armageddon.yonetici.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Protocol
import com.armageddon.yonetici.data.RemoteItem
import com.armageddon.yonetici.data.RemoteOps
import com.armageddon.yonetici.data.Server
import com.armageddon.yonetici.data.isSafeRemoteName
import com.armageddon.yonetici.data.openRemote
import com.armageddon.yonetici.ops.Msg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun NetworkScreen(vm: Vm) {
    var n by remember { mutableIntStateOf(0) }
    val list = remember(n) { vm.app.servers.list() }
    var edit by remember { mutableStateOf<Server?>(null) }
    edit?.let { ServerDialog(it, { edit = null }) { s -> vm.app.servers.save(s); n++ } }
    val fresh = { edit = Server(name = "", protocol = Protocol.SMB, host = "", port = 445, path = "/", user = "", password = "") }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.network), { vm.back() }) { Ic(Icons.Rounded.Add, stringResource(R.string.add_server), fresh) }
        if (list.isEmpty()) Empty(Icons.Rounded.Lan, stringResource(R.string.no_servers), stringResource(R.string.no_servers_sub)) { MainBtn(stringResource(R.string.add_server), fresh) }
        else LazyColumn(Modifier.padding(top = 6.dp)) {
            items(list, key = { it.id }) { s ->
                val del = stringResource(R.string.remove_server_text, s.name)
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                    SettingRow(Icons.Outlined.Dns, s.name, sub = "${s.protocol.name} • ${s.host}", onClick = { vm.open(Screen.Remote(s)) }) {
                        Row { Ic(Icons.Outlined.Edit, stringResource(R.string.edit), { edit = s }, ak.dim)
                            Ic(Icons.Outlined.Delete, stringResource(R.string.delete), { vm.dialog = Dialog.Confirm(R.string.remove_server, del, R.string.delete, true) { vm.app.servers.remove(s); n++ } }, ak.dim) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerDialog(s: Server, onClose: () -> Unit, onSave: (Server) -> Unit) {
    var proto by remember { mutableStateOf(s.protocol) }
    var name by remember { mutableStateOf(s.name) }
    var host by remember { mutableStateOf(s.host) }
    var port by remember { mutableStateOf(s.port.toString()) }
    var path by remember { mutableStateOf(s.path) }
    var user by remember { mutableStateOf(s.user) }
    var pass by remember { mutableStateOf(s.password) }
    val h = host.trim()
    val p = port.toIntOrNull()?.takeIf { it in 1..65535 }
    val hostOk = h.isNotEmpty() && h.all { it.isLetterOrDigit() || it in ".-_" }
    Box2(stringResource(R.string.server), onClose, {
        MainBtn(stringResource(R.string.save), { onClose(); onSave(s.copy(name = name.trim().ifEmpty { h }, protocol = proto, host = h, port = p!!, path = "/" + path.trim().trim('/'), user = user.trim(), password = pass)) }, enabled = hostOk && p != null)
    }, keep = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Protocol.entries.forEach { x -> FilterChip(proto == x, { if (port == proto.port.toString()) port = x.port.toString(); proto = x }, { Text(x.name, fontSize = 15.sp) }) }
        }
        if (proto == Protocol.FTP) Text(stringResource(R.string.ftp_warning), Modifier.padding(vertical = 4.dp), fontSize = 14.sp)
        @Composable fun field(v: String, l: Int, type: KeyboardType = KeyboardType.Text, secret: Boolean = false, set: (String) -> Unit) = OutlinedTextField(v, set, Modifier.fillMaxWidth().padding(vertical = 3.dp), label = { Text(stringResource(l)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
        field(host, R.string.host, KeyboardType.Uri) { host = it }
        field(port, R.string.port, KeyboardType.Number) { port = it }
        field(user, R.string.user) { user = it }
        field(pass, R.string.password, KeyboardType.Password, true) { pass = it }
        field(path, R.string.start_folder, KeyboardType.Uri) { path = it }
        field(name, R.string.server_name) { name = it }
    }
}

@Composable
fun RemoteScreen(vm: Vm, s: Server) {
    var path by rememberSaveable(s.id) { mutableStateOf(s.path.ifEmpty { "/" }) }
    var items by remember { mutableStateOf<List<RemoteItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var mk by remember { mutableStateOf(false) }
    val pick = remember { mutableStateMapOf<String, RemoteItem>() }
    val version by vm.ops.version.collectAsState()
    LaunchedEffect(path, retry, version) {
        error = null; items = null; pick.clear()
        val r = withContext(Dispatchers.IO) { runCatching { openRemote(s).use { it.list(path) } } }
        r.onSuccess { l -> items = l.sortedWith(compareByDescending<RemoteItem> { it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }.onFailure { error = vm.ops.errorText(it) }
    }
    val up = { if (path == "/" || path == s.path) vm.back() else path = path.substringBeforeLast('/').ifEmpty { "/" } }
    androidx.activity.compose.BackHandler { if (pick.isNotEmpty()) pick.clear() else up() }
    val dest = File(vm.internalRoot, "Download")
    if (mk) {
        var name by remember { mutableStateOf("") }
        Box2(stringResource(R.string.new_folder), { mk = false }, { MainBtn(stringResource(R.string.create), { mk = false; val at = path; vm.ops.run(R.string.op_working, { _: Unit -> null }) { openRemote(s).use { it.mkdir(RemoteOps.join(at, name.trim())) } } }, enabled = isSafeRemoteName(name.trim())) }) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true)
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (pick.isEmpty()) s.name else stringResource(R.string.n_selected, pick.size), { if (pick.isNotEmpty()) pick.clear() else up() }) {
            val sel = pick.values.toList()
            if (sel.isNotEmpty()) {
                val done = stringResource(R.string.downloaded, dest.name)
                Ic(Icons.Outlined.Download, stringResource(R.string.download), { val at = path; pick.clear(); vm.ops.run(R.string.op_downloading, { _: Unit -> Msg(done) }) { p -> openRemote(s).use { RemoteOps.download(it, at, sel, dest, p) } } })
                val text = pluralStringResource(R.plurals.delete_forever_text, sel.size, sel.size); val gone = stringResource(R.string.deleted_forever)
                Ic(Icons.Outlined.Delete, stringResource(R.string.delete), {
                    val at = path
                    vm.dialog = Dialog.Confirm(R.string.delete_forever, text, R.string.delete, true) { pick.clear(); vm.ops.run(R.string.op_deleting, { _: Unit -> Msg(gone) }) { p -> openRemote(s).use { fs -> sel.forEach { p.check(); fs.delete(RemoteOps.join(at, it.name), it.isDir) } } } }
                }, Danger)
            } else Ic(Icons.Outlined.CreateNewFolder, stringResource(R.string.new_folder), { mk = true }, enabled = items != null)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) { Crumb(path, true) {} }
        Box(Modifier.weight(1f)) {
            val l = items
            when {
                error != null -> Empty(Icons.Rounded.CloudOff, stringResource(R.string.cannot_connect), error) { MainBtn(stringResource(R.string.try_again), { retry++ }) }
                l == null -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(42.dp))
                l.isEmpty() -> Empty(Icons.Rounded.Lan, stringResource(R.string.empty_folder))
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(l, key = { it.name }) { r ->
                        val flip = { if (pick.remove(r.name) == null) pick[r.name] = r }
                        RemoteRow(r, pick.isNotEmpty(), r.name in pick, { if (pick.isEmpty() && r.isDir) path = RemoteOps.join(path, r.name) else flip() }, flip)
                    }
                }
            }
        }
        val c = vm.clip
        if (c != null && !c.cut && items != null) {
            val sent = stringResource(R.string.uploaded)
            PasteBar(c.files.size, false, { vm.clip = null }) { val at = path; vm.clip = null; vm.ops.run(R.string.op_uploading, { _: Unit -> Msg(sent) }) { p -> openRemote(s).use { RemoteOps.upload(it, c.files, at, p) } } }
        } else if (items != null) Text(stringResource(R.string.upload_tip), Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), color = ak.dim, fontSize = 13.sp)
    }
}

@Composable
private fun RemoteRow(r: RemoteItem, selecting: Boolean, on: Boolean, onClick: () -> Unit, onLong: () -> Unit) =
    FileRow(FileItem("", r.name, r.isDir, r.size, r.modified), selecting, on, onClick, onLong, null)
