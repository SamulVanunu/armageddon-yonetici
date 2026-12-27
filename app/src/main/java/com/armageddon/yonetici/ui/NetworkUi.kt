package com.armageddon.yonetici.ui

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cloud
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.DriveFs
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Protocol
import com.armageddon.yonetici.data.Arranges
import com.armageddon.yonetici.data.Quota
import com.armageddon.yonetici.data.Reconnect
import com.armageddon.yonetici.data.RemoteItem
import com.armageddon.yonetici.data.RemoteOps
import com.armageddon.yonetici.data.Server
import com.armageddon.yonetici.data.isSafeRemoteName
import com.armageddon.yonetici.ops.Msg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun NetworkScreen(vm: Vm) {
    var n by remember { mutableIntStateOf(0) }
    val list = remember(n) { vm.app.servers.list() }
    var edit by remember { mutableStateOf<Server?>(null) }; var adding by remember { mutableStateOf(false) }; var dav by remember { mutableStateOf<Dav?>(null) }
    val opened = { s: Server -> n++; vm.open(Screen.Remote(s)) }
    val login = rememberCloudLogin(vm, opened)
    edit?.let { s -> if (s.protocol == Protocol.WEBDAV) DavBox(vm, Dav.of(s), s, { edit = null }) { n++ } else ServerDialog(s, { edit = null }) { vm.app.servers.save(it); n++ } }
    dav?.let { DavBox(vm, it, null, { dav = null }, opened) }
    val picker = rememberDocPicker(vm); val sending = vm.clip?.takeIf { !it.cut }?.files.orEmpty()
    if (adding) AddBox(vm.app.clouds.offered, { adding = false }, login, { dav = it }, picker?.get) { edit = Server(name = "", protocol = Protocol.SMB, host = "", port = 445, path = "/", user = "", password = "") }
    NetworkContent(list, sending.size, { vm.back() }, { adding = true }, { vm.open(Screen.Remote(it)) }, { edit = it }, { vm.clip = null }, picker?.let { d -> if (sending.isEmpty()) d.get else if (sending.any { it.isDirectory }) null else ({ vm.clip = null; d.put(sending) }) }) { s ->
        vm.dialog = Dialog.Confirm(if (s.protocol.cloud) R.string.remove_account else R.string.remove_server, vm.app.loc.getString(if (s.protocol.cloud) R.string.remove_account_text else R.string.remove_server_text, s.name), R.string.remove, true) { vm.app.clouds.remove(s); n++ }
    }
}
@Composable
fun NetworkContent(list: List<Server>, sending: Int, onBack: () -> Unit, onAdd: () -> Unit, onOpen: (Server) -> Unit, onEdit: (Server) -> Unit, onCancel: () -> Unit, picker: (() -> Unit)? = null, onRemove: (Server) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.network), onBack) { Ic(Icons.Rounded.Add, stringResource(R.string.add_account), onAdd) }
        Box(Modifier.weight(1f)) {
            if (list.isEmpty()) Empty(Icons.Rounded.Cloud, stringResource(R.string.no_servers), stringResource(R.string.no_servers_sub)) {
                MainBtn(stringResource(R.string.add_account), onAdd)
                if (picker != null) TextBtn(stringResource(if (sending > 0) R.string.picker_put else R.string.picker_get), picker)
            }
            else LazyColumn(Modifier.fillMaxSize().padding(top = 6.dp)) {
                for ((cloud, part) in list.groupBy { it.protocol.cloud }.toSortedMap(compareByDescending { it })) {
                    item(key = "b$cloud") { SectionTitle(stringResource(if (cloud) R.string.clouds else R.string.computers)) }
                    items(part, key = { it.id }) { s ->
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                            SettingRow(if (cloud) Icons.Outlined.Cloud else Icons.Outlined.Dns, s.name, sub = if (cloud) s.user else "${s.protocol.label} • ${s.host}", onClick = { onOpen(s) }) {
                                Row { if (!cloud || s.protocol == Protocol.WEBDAV) Ic(Icons.Outlined.Edit, stringResource(R.string.edit), { onEdit(s) }, ak.dim)
                                    Ic(Icons.Outlined.Delete, stringResource(R.string.remove), { onRemove(s) }, ak.dim) }
                            }
                        }
                    }
                }
                if (picker != null) item(key = "picker") {
                    SectionTitle(stringResource(R.string.picker))
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) { SettingRow(Icons.Outlined.PhoneAndroid, stringResource(if (sending > 0) R.string.picker_put else R.string.picker_get), sub = stringResource(R.string.picker_sub), onClick = picker) }
                }
            }
        }
        if (sending > 0) Row(Modifier.fillMaxWidth().background(ak.cardHi).navigationBarsPadding().padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(pluralStringResource(R.plurals.pick_account, sending, sending), Modifier.weight(1f), color = ak.text, fontSize = 15.sp, lineHeight = 21.sp); TextBtn(stringResource(R.string.cancel), onCancel)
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
            Protocol.entries.filter { !it.cloud }.forEach { x -> FilterChip(proto == x, { if (port == proto.port.toString()) port = x.port.toString(); proto = x }, { Text(x.name, fontSize = 15.sp) }) }
        }
        if (proto == Protocol.FTP) Text(stringResource(R.string.ftp_warning), Modifier.padding(vertical = 4.dp), fontSize = 14.sp)
        @Composable fun field(v: String, l: Int, type: KeyboardType = KeyboardType.Text, secret: Boolean = false, set: (String) -> Unit) = OutlinedTextField(v, set, Modifier.fillMaxWidth().tvEdit().padding(vertical = 3.dp), label = { Text(stringResource(l)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false, imeAction = if (l == R.string.server_name) ImeAction.Done else ImeAction.Next), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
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
    val drive = s.protocol == Protocol.GDRIVE
    var path by rememberSaveable(s.id) { mutableStateOf(if (drive) "/" + DriveFs.MINE else s.path.ifEmpty { "/" }) }
    var items by remember { mutableStateOf<List<RemoteItem>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var mk by remember { mutableStateOf(false) }
    val pick = remember { mutableStateMapOf<String, RemoteItem>() }
    var quota by remember(s.id) { mutableStateOf<Quota?>(null) }; var menu by remember { mutableStateOf<RemoteItem?>(null) }; var rename by remember { mutableStateOf<RemoteItem?>(null) }
    val login = rememberCloudLogin(vm) { retry++ }
    val version by vm.ops.version.collectAsState()
    LaunchedEffect(path, retry, version) {
        error = null; items = null; pick.clear()
        val r = withContext(Dispatchers.IO) { runCatching { vm.app.clouds.open(s).use { it.list(path) } } }
        r.onSuccess { l -> items = l.distinctBy { it.name }.sortedWith(compareByDescending<RemoteItem> { it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }.onFailure { error = it }
    }
    if (drive) LaunchedEffect(retry, version) { withContext(Dispatchers.IO) { runCatching { vm.app.clouds.open(s).use { (it as Arranges).quota() } } }.onSuccess { quota = it } }
    // TV'de liste gelince odak ilk satıra, geri çıkınca içinden çıkılan klasöre gelir.
    val tv = LocalTv.current; val row = remember { FocusRequester() }; var target by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(items) { if (tv && !items.isNullOrEmpty()) { kotlinx.coroutines.delay(120); runCatching { row.requestFocus() } } }
    val up = { if (path == "/" || (drive && DriveFs.isPart(path)) || path == s.path) vm.back() else { target = path.substringAfterLast('/'); path = path.substringBeforeLast('/').ifEmpty { "/" } } }
    androidx.activity.compose.BackHandler { if (pick.isNotEmpty()) pick.clear() else up() }
    val dest = File(vm.internalRoot, "Download")
    if (mk) {
        var name by remember { mutableStateOf("") }
        Box2(stringResource(R.string.new_folder), { mk = false }, { MainBtn(stringResource(R.string.create), { mk = false; val at = path; vm.ops.run(R.string.op_working, { _: Unit -> null }) { vm.app.clouds.open(s).use { it.mkdir(RemoteOps.join(at, name.trim())) } } }, enabled = isSafeRemoteName(name.trim())) }, first = true) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().tvEdit(), singleLine = true)
        }
    }
    val done = stringResource(R.string.downloaded, dest.name)
    val download = { l: List<RemoteItem> ->
        val at = path; pick.clear()
        vm.ops.run(R.string.op_downloading, { skipped: Int -> Msg(if (skipped == 0) done else vm.app.loc.resources.getQuantityString(R.plurals.not_a_file, skipped, skipped)) }) { p -> vm.app.clouds.open(s).use { RemoteOps.download(it, at, l, dest, p) } }
    }
    val delete = { l: List<RemoteItem> ->
        val at = path; val q = vm.app.loc.resources; val cloud = s.protocol.cloud; val gone = q.getString(if (cloud) R.string.cloud_deleted else R.string.deleted_forever)
        val text = q.getQuantityString(if (drive) R.plurals.drive_delete_text else if (cloud) R.plurals.cloud_delete_text else R.plurals.delete_forever_text, l.size, l.size)
        vm.dialog = Dialog.Confirm(if (cloud) R.string.delete else R.string.delete_forever, text, R.string.delete, true) { pick.clear(); vm.ops.run(R.string.op_deleting, { _: Unit -> Msg(gone) }) { p -> vm.app.clouds.open(s).use { fs -> l.forEach { p.check(); fs.delete(RemoteOps.join(at, it.name), it.isDir) } } } }
    }
    val hold = { l: List<RemoteItem>, cut: Boolean -> vm.cloudClip = CloudClip(s.id, path, l, cut); vm.clip = null; pick.clear() }
    val acts = CloudActions({ hold(it, false) }, { hold(it, true) }, download, { rename = it }, delete, { vm.openLink(it) })
    // Başkasının paylaştığı dosya kopyalanabilir ama yeri değiştirilemez.
    val edit = path != "/" + DriveFs.SHARED; val write = !drive || DriveFs.canWrite(path)
    menu?.let { m -> CloudMenuSheet(m, edit, acts) { menu = null } }
    rename?.let { x -> NameDialog(stringResource(R.string.rename), x.name, !x.isDir, stringResource(R.string.save), null, { rename = null }, items.orEmpty().mapTo(HashSet()) { it.name }) { n ->
        val at = path; pick.clear(); if (n != x.name) vm.ops.run(R.string.op_working, { _: Unit -> null }) { vm.app.clouds.open(s).use { (it as Arranges).rename(RemoteOps.join(at, x.name), n) } }
    } }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (pick.isEmpty()) s.name else stringResource(R.string.n_selected, pick.size), { if (pick.isNotEmpty()) pick.clear() else up() }) {
            val sel = pick.values.toList()
            if (sel.isNotEmpty()) {
                if (drive) Ic(Icons.Rounded.SelectAll, stringResource(R.string.select_all), { items.orEmpty().forEach { pick[it.name] = it } })
                else { Ic(Icons.Outlined.Download, stringResource(R.string.download), { download(sel) }); Ic(Icons.Outlined.Delete, stringResource(R.string.delete), { delete(sel) }, Danger) }
            } else Ic(Icons.Outlined.CreateNewFolder, stringResource(R.string.new_folder), { mk = true }, enabled = items != null && write)
        }
        if (drive) DriveHead(s.user, quota, path) { pick.clear(); target = null; path = it }
        if (!drive || !DriveFs.isPart(path)) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) { Crumb(if (drive) drivePath(path) else path, true) {} }
        Box(Modifier.weight(1f)) {
            val l = items
            when {
                error != null -> Empty(Icons.Rounded.CloudOff, stringResource(R.string.cannot_connect), if (s.protocol.cloud && s.protocol != Protocol.WEBDAV && (error is java.net.UnknownHostException || error is java.net.ConnectException || error is java.net.SocketTimeoutException)) stringResource(R.string.err_offline) else vm.ops.errorText(error!!)) {
                    // Süresi biten bulut girişi aynı satırın üstüne yenilenir.
                    if (error is Reconnect || (error is com.armageddon.yonetici.data.AuthException && s.protocol.cloud && s.protocol != Protocol.WEBDAV)) MainBtn(stringResource(R.string.reconnect), { login(s.protocol) }) else MainBtn(stringResource(R.string.try_again), { retry++ })
                }
                l == null -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(42.dp))
                l.isEmpty() -> Empty(if (s.protocol.cloud) Icons.Rounded.Cloud else Icons.Rounded.Lan, stringResource(R.string.empty_folder))
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(l, key = { it.name }) { r ->
                        // Ortak drive'ların kendisi seçilmez, yalnız içine girilir.
                        val fixed = drive && path == "/" + DriveFs.DRIVES
                        val flip = { if (!fixed) { if (pick.remove(r.name) == null) pick[r.name] = r } }
                        RemoteRow(r, pick.isNotEmpty(), r.name in pick, { if (pick.isNotEmpty()) flip() else if (r.isDir) { target = null; path = RemoteOps.join(path, r.name) } else if (r.link != null) vm.openLink(r.link) else vm.peekRemote(s, RemoteOps.join(path, r.name), r) }, flip, if (drive && !fixed) ({ menu = r }) else null, if (tv && r.name == (l.firstOrNull { it.name == target } ?: l[0]).name) row else null)
                    }
                }
            }
        }
        val c = vm.clip; val cc = vm.cloudClip?.takeIf { it.server == s.id }
        if (drive && pick.isNotEmpty()) CloudSelectionBar(pick.values.toList(), edit, acts)
        else if (cc != null && items != null && write) PasteBar(cc.items.size, cc.cut, { vm.cloudClip = null }) {
            val at = path; vm.cloudClip = null; val n = cc.items.size
            vm.ops.run(if (cc.cut) R.string.op_moving else R.string.op_copying, { _: Unit -> Msg(vm.app.loc.resources.getQuantityString(if (cc.cut) R.plurals.moved else R.plurals.copied, n, n)) }) { p -> vm.app.clouds.open(s).use { RemoteOps.arrange(it, cc.dir, cc.items, at, cc.cut, p) } }
        } else if (c != null && !c.cut && items != null && write) {
            val sent = stringResource(R.string.uploaded)
            PasteBar(c.files.size, false, { vm.clip = null }) { val at = path; vm.clip = null; vm.ops.run(R.string.op_uploading, { _: Unit -> Msg(sent) }) { p -> vm.app.clouds.open(s).use { RemoteOps.upload(it, c.files, at, p) } } }
        } else if (items != null && write) Text((if (tv && drive) stringResource(R.string.drive_tv_tip) + " " else "") + stringResource(R.string.upload_tip), Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), color = ak.dim, fontSize = 13.sp)
    }
}

@Composable
fun RemoteRow(r: RemoteItem, selecting: Boolean, on: Boolean, onClick: () -> Unit, onLong: () -> Unit, onMore: (() -> Unit)? = null, focus: FocusRequester? = null) {
    val tv = LocalTv.current
    // Kumandada satırın içindeki düğmeye geçilemez; menüyü sağ tuş ya da Menü tuşu açar.
    val keys = if (tv && onMore != null && !selecting) Modifier.onPreviewKeyEvent { e -> (e.key == Key.DirectionRight || e.key == Key.Menu).also { if (it && e.type == KeyEventType.KeyUp) onMore() } } else Modifier
    Box(keys.then(if (focus != null) Modifier.focusRequester(focus) else Modifier)) { FileRow(FileItem("", r.name, r.isDir, r.size, r.modified), selecting, on, onClick, onLong, onMore, cloudMeta(r), r.name + r.ext) }
}
