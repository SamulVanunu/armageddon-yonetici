package com.armageddon.yonetici.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Qr
import com.armageddon.yonetici.ops.AppHost
import com.armageddon.yonetici.ops.Ask
import com.armageddon.yonetici.ops.Job
import com.armageddon.yonetici.ops.LinkShare
import com.armageddon.yonetici.ops.NearbyService
import com.armageddon.yonetici.ops.Outgoing
import com.armageddon.yonetici.ops.Peer
import com.armageddon.yonetici.ops.Step
import com.armageddon.yonetici.ops.lanInterfaces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Green = Color(0xFF3FC47F)

class NearState(
    val peers: List<Peer>, val jobs: List<Job>, val items: List<Outgoing>, val name: String, val place: String, val always: Boolean, val address: String?, val searching: Boolean = false,
)
class NearActions(
    val web: (() -> Unit)? = null, val send: (Peer) -> Unit = {}, val pick: (() -> Unit)? = null, val qr: () -> Unit = {}, val address: () -> Unit = {}, val rename: () -> Unit = {}, val place: () -> Unit = {}, val always: () -> Unit = {},
    val cancel: (Job) -> Unit = {}, val show: (Job) -> Unit = {}, val drop: (Job) -> Unit = {}, val back: () -> Unit = {},
)

@Composable
fun NearbyScreen(vm: Vm) {
    val n = vm.app.nearby
    val peers by n.peers.collectAsState(); val jobs by n.jobs.collectAsState(); val port by n.port.collectAsState(); val s by vm.prefs.state.collectAsState()
    val tv = LocalTv.current; val scope = rememberCoroutineScope(); val c = LocalContext.current
    val owner = LocalLifecycleOwner.current; val view = LocalView.current
    // Yalnız bu ekran görünürken aranır ve dinlenir.
    DisposableEffect(owner) {
        val go = { Thread { runCatching { n.hold("ekran") }.onFailure { vm.ops.say(vm.ops.errorText(it)) } }.start() }
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_START) go() else if (e == Lifecycle.Event.ON_STOP) Thread { n.release("ekran") }.start() }
        owner.lifecycle.addObserver(o); view.keepScreenOn = true
        onDispose { owner.lifecycle.removeObserver(o); view.keepScreenOn = false; Thread { n.release("ekran") }.start() }
    }
    val address by produceState<String?>(null, port) { while (true) { value = withContext(Dispatchers.IO) { lanInterfaces().firstOrNull()?.second?.hostAddress }; delay(4000) } }
    var typing by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf(false) }; var pin by remember { mutableStateOf<Peer?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { if (it.isNotEmpty()) vm.shared(it, null) }
    val chooseFirst = stringResource(R.string.near_pick_first); val missing = stringResource(R.string.near_not_there)
    val send = { p: Peer, code: String? -> if (vm.outgoing.isEmpty()) vm.ops.say(chooseFirst) else vm.sentTo[n.send(p, vm.outgoing, code)] = p }
    // Karşı taraf PIN istiyorsa sorulur ve yeniden gönderilir.
    LaunchedEffect(jobs) { jobs.firstOrNull { it.step == Step.PIN }?.let { j -> pin = vm.sentTo[j.id]; n.forget(j.id) } }

    if (typing) OneField(stringResource(R.string.type_address), stringResource(R.string.near_address_hint), "", KeyboardType.Uri, { typing = false }) { a ->
        typing = false; scope.launch { if (!withContext(Dispatchers.IO) { n.find(a) }) vm.ops.say(missing) }
    }
    if (naming) OneField(stringResource(R.string.near_name), stringResource(R.string.near_name_hint), s.nearName.ifEmpty { AppHost.defaultName(c) }, KeyboardType.Text, { naming = false }) { a -> naming = false; vm.prefs.update { it.copy(nearName = a.take(40)) } }
    pin?.let { p -> OneField(p.name, stringResource(R.string.near_pin), "", KeyboardType.NumberPassword, { pin = null }) { a -> pin = null; send(p, a) } }

    NearbyContent(
        NearState(peers, jobs, vm.outgoing, s.nearName.ifEmpty { AppHost.defaultName(c) }, vm.placeName(AppHost(vm.app).dest().path), s.nearAlways, address?.let { if (port == com.armageddon.yonetici.ops.Nearby.PORT || port == 0) it else "$it:$port" }, port != 0),
        NearActions({ vm.open(Screen.NearDrop) }, { send(it, null) }, if (tv) null else ({ runCatching { pick.launch("*/*") } }), { vm.open(Screen.NearLink) }, { typing = true }, { naming = true },
            { vm.choosePlace(R.string.save_place, R.string.near_save_here, "Download", AppHost(vm.app).dest().path) { p -> vm.prefs.update { it.copy(nearDir = p) }; if (vm.screen != Screen.Nearby) vm.open(Screen.Nearby) } },
            { vm.prefs.update { it.copy(nearAlways = !it.nearAlways) }; if (vm.prefs.value.nearAlways) NearbyService.start(vm.app) },
            { n.cancel(it.id) }, { j -> j.paths.firstOrNull()?.let { p -> File(p).parent?.let { vm.openFolder(it) } } }, { n.forget(it.id) }) { vm.back() },
    )
}

@Composable
fun NearbyContent(s: NearState, a: NearActions) {
    val tv = LocalTv.current
    if (tv) Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            TopBar(stringResource(R.string.near), null)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 4.dp, end = 10.dp, bottom = 40.dp)) { devices(s, a, true); me(s, a, true) }
        }
        LazyColumn(Modifier.width(320.dp).fillMaxHeight().background(if (ak.dark) Color(0xFF0B0F18) else ak.card), contentPadding = PaddingValues(start = 14.dp, end = 28.dp, top = 30.dp, bottom = 40.dp)) {
            item { Text(stringResource(R.string.near_jobs), Modifier.padding(start = 8.dp, bottom = 8.dp), color = ak.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
            if (s.jobs.isEmpty()) item { Text(stringResource(R.string.near_none_yet), Modifier.padding(start = 8.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 20.sp) }
            items(s.jobs, key = { it.id }) { JobRow(it, a) }
        }
    } else Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.near), a.back)
        // Yeni aktarım listenin başına eklenir; liste eski yerini korursa ekranın üstünde görünmez kalır.
        val list = rememberLazyListState(); val live = s.jobs.count { it.step.live }
        LaunchedEffect(live) { if (live > 0) list.animateScrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 90.dp)) {
            if (s.jobs.any { it.step.live }) items(s.jobs.filter { it.step.live }, key = { "c${it.id}" }) { JobRow(it, a) }
            devices(s, a, false)
            val old = s.jobs.filter { !it.step.live }
            if (old.isNotEmpty()) { item { SectionTitle(stringResource(R.string.near_jobs)) }; items(old, key = { it.id }) { JobRow(it, a) } }
            me(s, a, false)
        }
    }
}

private fun LazyListScope.devices(s: NearState, a: NearActions, tv: Boolean) {
    if (s.items.isNotEmpty()) item(key = "secilen") {
        Card(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(Modifier.padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val one = s.items.singleOrNull()
                    Text(one?.let { it.text ?: it.name.substringAfterLast('/') } ?: pluralStringResource(R.plurals.files_n, s.items.size, s.items.size), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                    Text(size(s.items.sumOf { it.size }) + " • " + stringResource(R.string.near_tap_device), Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp)
                }
                if (s.items.none { it.text != null }) Ic(Icons.Rounded.QrCode2, stringResource(R.string.near_qr), a.qr, ak.blueText)
            }
        }
    } else if (a.pick != null) item(key = "sec") {
        Card(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), a.pick) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(ak.blue), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, tint = Color.White) }
                Column(Modifier.padding(start = 16.dp)) { Text(stringResource(R.string.near_pick), fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.near_pick_sub), Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp) }
            }
        }
    }
    item(key = "baslik") { SectionTitle(stringResource(R.string.near_devices)) }
    items(s.peers, key = { "p${it.id}" }) { p -> Line(when (p.type) { "tv" -> Icons.Outlined.Tv; "mobile" -> Icons.Outlined.Smartphone; else -> Icons.Outlined.Computer }, p.name, listOf(p.model, p.host).filter { it.isNotBlank() }.joinToString(" • "), tint = ak.blueText) { a.send(p) } }
    item(key = "ara") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.address != null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(if (s.address == null) stringResource(R.string.no_wifi) else if (s.peers.isEmpty()) stringResource(R.string.near_looking) else stringResource(R.string.near_looking_more), Modifier.padding(start = if (s.address != null) 16.dp else 0.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
    item(key = "adres") { Line(Icons.Outlined.Keyboard, stringResource(R.string.type_address), stringResource(R.string.near_address_sub)) { a.address() } }
    if (s.items.isEmpty() && a.web != null) item(key = "tarayici") { Line(Icons.Rounded.QrCode2, stringResource(R.string.drop), stringResource(R.string.drop_sub), tint = ak.blueText) { a.web.invoke() } }
}
private fun LazyListScope.me(s: NearState, a: NearActions, tv: Boolean) {
    item(key = "ben") {
        SectionTitle(stringResource(R.string.near_me))
        Line(if (tv) Icons.Outlined.Tv else Icons.Outlined.Smartphone, s.name, if (s.address != null) stringResource(R.string.near_seen_as, s.address) else stringResource(R.string.no_wifi), trail = { Icon(Icons.Outlined.Edit, stringResource(R.string.rename), Modifier.size(20.dp), tint = ak.dim) }) { a.rename() }
        Line(Icons.Outlined.FolderOpen, stringResource(R.string.save_place), s.place) { a.place() }
        Line(Icons.Outlined.WifiTethering, stringResource(R.string.near_always), stringResource(R.string.near_always_sub), trail = { Toggle(s.always) }) { a.always() }
    }
}

@Composable
private fun Line(icon: ImageVector, title: String, sub: String, tint: Color = ak.dim, trail: (@Composable () -> Unit)? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 66.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(26.dp), tint = tint)
    Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
        Text(title, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotEmpty()) Text(sub, Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    trail?.invoke()
}

@Composable
private fun JobRow(j: Job, a: NearActions) {
    val c = LocalContext.current
    val bad = j.step in listOf(Step.FAILED, Step.PARTIAL, Step.NO_SPACE, Step.REFUSED, Step.BUSY)
    val open = j.incoming && j.paths.isNotEmpty() && !j.step.live
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(14.dp)).then(if (open) Modifier.clickable(role = Role.Button) { a.show(j) } else Modifier.tvStop()).padding(start = 16.dp, end = 2.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (j.incoming) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, null, Modifier.size(24.dp), tint = if (bad) Danger else if (j.step == Step.DONE) Green else ak.blueText)
        Column(Modifier.weight(1f).padding(start = 18.dp, end = 6.dp)) {
            Text(stringResource(if (j.incoming) R.string.near_from else R.string.near_to, j.peer), color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (j.step == Step.RUNNING) Bar(j.fraction, Modifier.fillMaxWidth().padding(vertical = 7.dp), 6.dp)
            val files = pluralStringResource(R.plurals.files_n, j.count, j.count)
            Text(when (j.step) {
                Step.WAITING -> stringResource(R.string.near_waiting)
                Step.RUNNING -> listOfNotNull("${size(j.done)} / ${size(j.total)}", if (j.speed > 0) size(j.speed) + stringResource(R.string.per_second) else null, if (j.left >= 0) NearbyService.duration(c, j.left) else null).joinToString(" • ")
                Step.DONE -> "$files, ${size(j.total)}" + if (open) " • " + stringResource(R.string.near_show) else ""
                Step.PARTIAL -> pluralStringResource(R.plurals.near_partial, j.failed, j.failed)
                Step.REFUSED -> stringResource(R.string.near_refused); Step.BUSY -> stringResource(R.string.near_busy); Step.NO_SPACE -> stringResource(R.string.err_space)
                Step.CANCELLED -> stringResource(R.string.cancelled); else -> stringResource(R.string.near_failed)
            }, Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp)
        }
        if (j.step.live) Ic(Icons.Rounded.Close, stringResource(R.string.cancel), { a.cancel(j) }, ak.dim) else if (!LocalTv.current) Ic(Icons.Rounded.Close, stringResource(R.string.clear), { a.drop(j) }, ak.dim)
    }
}

@Composable
fun OneField(title: String, hint: String, initial: String, type: KeyboardType, onClose: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }; val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { f.requestFocus() } }
    val ok = v.isNotBlank(); val go = { if (ok) onOk(v.trim()) }
    Box2(title, onClose, { MainBtn(stringResource(R.string.ok), go, enabled = ok) }, keep = true) {
        Text(hint, Modifier.padding(bottom = 10.dp), fontSize = 15.sp, lineHeight = 21.sp)
        OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth().tvEdit().focusRequester(f), singleLine = true, textStyle = TextStyle(ak.text, 17.sp), shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onDone = { go() }))
    }
}

/** Uygulaması olmayan cihaz karekodu okutur, dosyaları tarayıcıdan indirir. */
@Composable
fun NearLinkScreen(vm: Vm) {
    val c = LocalContext.current; val view = LocalView.current
    val link = remember { runCatching { LinkShare(vm.outgoing, vm.prefs.value.nearName.ifEmpty { AppHost.defaultName(c) }) }.getOrNull() }
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false; Thread { link?.stop() }.start() } }
    val ip by produceState<String?>(null) { value = withContext(Dispatchers.IO) { lanInterfaces().firstOrNull()?.second?.hostAddress } }
    val taken by (link?.taken ?: remember { kotlinx.coroutines.flow.MutableStateFlow(0) }).collectAsState()
    NearLinkContent(ip?.let { link?.url(it) }, vm.outgoing.size, vm.outgoing.sumOf { it.size }, taken) { vm.back() }
}
@Composable
fun NearLinkContent(url: String?, count: Int, total: Long, taken: Int, onBack: () -> Unit) = Column(Modifier.fillMaxSize()) {
    TopBar(stringResource(R.string.near_qr), onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (url == null) { Text(stringResource(R.string.no_wifi), color = ak.dim, fontSize = 16.sp); return@Column }
        QrBox(url, if (LocalTv.current) 230.dp else 264.dp)
        SelectionContainer { Text(url, Modifier.padding(top = 20.dp), color = ak.blueText, fontSize = 17.sp, fontWeight = FontWeight.Medium) }
        Text(pluralStringResource(R.plurals.files_n, count, count) + ", " + size(total) + if (taken > 0) " • " + pluralStringResource(R.plurals.near_taken, taken, taken) else "", Modifier.padding(top = 8.dp), color = ak.text, fontSize = 15.sp)
        Text(stringResource(R.string.near_qr_text), Modifier.padding(top = 22.dp).width(420.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 22.sp)
    }
}

@Composable
internal fun QrBox(url: String, side: androidx.compose.ui.unit.Dp) {
    val m = remember(url) { Qr.make(url) }; val label = stringResource(R.string.near_qr)
    Canvas(Modifier.size(side).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(20.dp).semantics { contentDescription = label }) {
        val u = size.width / m.size; m.forEachIndexed { y, r -> r.forEachIndexed { x, on -> if (on) drawRect(Color.Black, Offset(x * u, y * u), Size(u + .6f, u + .6f)) } }
    }
}

/** iPhone ya da bilgisayar, uygulama kurmadan tarayıcıdan dosya yollar. Yalnız bu ekran görünürken çalışır. */
@Composable
fun NearDropScreen(vm: Vm) {
    val c = LocalContext.current; val view = LocalView.current; val owner = LocalLifecycleOwner.current; val n = vm.app.nearby
    val web = remember { com.armageddon.yonetici.ops.WebDrop(n, vm.prefs.value.nearName.ifEmpty { AppHost.defaultName(c) }) }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_START) Thread { runCatching { web.start() }.onFailure { vm.ops.say(vm.ops.errorText(it)) } }.start() else if (e == Lifecycle.Event.ON_STOP) Thread { web.stop() }.start() }
        owner.lifecycle.addObserver(o); view.keepScreenOn = true
        onDispose { owner.lifecycle.removeObserver(o); view.keepScreenOn = false; Thread { web.stop() }.start() }
    }
    val port by web.port.collectAsState(); val code by web.code.collectAsState(); val jobs by n.jobs.collectAsState()
    val ip by produceState<String?>("") { while (true) { value = withContext(Dispatchers.IO) { lanInterfaces().firstOrNull()?.second?.hostAddress }; delay(4000) } }
    val on = ip.orEmpty().isNotEmpty() && port != 0
    NearDropContent(if (on) web.url(ip!!) else null, if (on) web.address(ip!!) else "", code, ip == null, vm.placeName(AppHost(vm.app).dest().path), jobs.filter { it.incoming },
        NearActions(cancel = { n.cancel(it.id) }, show = { j -> j.paths.firstOrNull()?.let { p -> File(p).parent?.let { vm.openFolder(it) } } }, drop = { n.forget(it.id) }) { vm.back() })
}
@Composable
fun NearDropContent(url: String?, address: String, code: String, noWifi: Boolean, place: String, jobs: List<Job>, a: NearActions) {
    val tv = LocalTv.current
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Text(stringResource(R.string.drop_how), color = ak.text, fontSize = if (tv) 20.sp else 17.sp, lineHeight = if (tv) 28.sp else 24.sp, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.drop_or), Modifier.padding(top = 20.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
            Text(address, Modifier.padding(top = 4.dp), color = ak.blueText, fontSize = if (tv) 28.sp else 23.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.drop_code), Modifier.padding(end = 12.dp), color = ak.dim, fontSize = 15.sp)
                Text(code, color = ak.text, fontSize = if (tv) 28.sp else 23.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
            }
            Text(stringResource(R.string.drop_note, place), Modifier.padding(top = 18.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
    val body: @Composable () -> Unit = {
        if (url == null) Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) { if (!noWifi) CircularProgressIndicator(Modifier.padding(end = 16.dp).size(20.dp), strokeWidth = 2.dp); Text(stringResource(if (noWifi) R.string.no_wifi else R.string.drop_opening), color = ak.dim, fontSize = 16.sp) }
        else if (tv) Row(Modifier.fillMaxWidth().tvStop().padding(start = 24.dp, end = 36.dp, top = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) { QrBox(url, 270.dp); words(Modifier.weight(1f)) }
        else Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) { QrBox(url, 264.dp); words(Modifier.padding(top = 24.dp).fillMaxWidth()) }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.drop), if (tv) null else a.back)
        val list = rememberLazyListState(); val live = jobs.count { it.step.live }
        LaunchedEffect(live) { if (live > 0) list.animateScrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 60.dp)) {
            items(jobs.filter { it.step.live }, key = { "c${it.id}" }) { JobRow(it, a) }
            item(key = "karekod") { body() }
            val old = jobs.filter { !it.step.live }
            if (old.isNotEmpty()) { item { SectionTitle(stringResource(R.string.near_jobs)) }; items(old, key = { it.id }) { JobRow(it, a) } }
        }
    }
}

/** Gelen istek: hangi ekranda olunursa olunsun sorulur. */
@Composable
fun NearbyAsk(vm: Vm, onNotify: () -> Unit) {
    val n = vm.app.nearby; val ask by n.ask.collectAsState(); val s by vm.prefs.state.collectAsState()
    LaunchedEffect(s.nearAlways) { if (s.nearAlways) onNotify() }
    val a = ask ?: return
    AskBox(a, vm.placeName(AppHost(vm.app).dest().path)) { yes, always ->
        if (a.web) a.stay = yes && always
        else if (yes && always) vm.prefs.update { p -> p.copy(trusted = p.trusted.filter { !it.startsWith(a.peer.id) } + "${a.peer.id}|${a.peer.name}") }
        n.reply(a, yes)
    }
}
@Composable
fun AskBox(a: Ask, place: String, onAnswer: (Boolean, Boolean) -> Unit) {
    val c = LocalContext.current; var always by remember(a) { mutableStateOf(false) }; val f = remember { FocusRequester() }
    LaunchedEffect(a) { repeat(8) { delay(80); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    if (a.text != null) {
        Box2(stringResource(R.string.near_text_from, a.peer.name), { onAnswer(false, false) }, { MainBtn(stringResource(R.string.copy), { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, a.text)); onAnswer(true, false) }, Modifier.focusRequester(f)) }, keep = true) {
            SelectionContainer { Text(a.text, color = ak.text, fontSize = 16.sp, lineHeight = 23.sp) }
        }
        return
    }
    androidx.compose.material3.AlertDialog(
        { onAnswer(false, false) }, { MainBtn(stringResource(R.string.near_yes), { onAnswer(true, always) }, Modifier.focusRequester(f)) }, dismissButton = { TextBtn(stringResource(R.string.near_no), { onAnswer(false, false) }) },
        title = { Text(stringResource(R.string.near_wants, a.peer.name), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold) }, shape = RoundedCornerShape(22.dp), containerColor = ak.card, titleContentColor = ak.text, textContentColor = ak.dim,
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = false),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                a.files.take(4).forEach { x -> Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Text(x.name, Modifier.weight(1f), color = ak.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis); Text(size(x.size), fontSize = 14.sp) } }
                if (a.files.size > 4) Text(pluralStringResource(R.plurals.near_more, a.files.size - 4, a.files.size - 4), Modifier.padding(vertical = 4.dp), fontSize = 15.sp)
                Text(stringResource(R.string.near_total, size(a.total), place), Modifier.padding(top = 10.dp), fontSize = 14.sp, lineHeight = 20.sp)
                // Yalnız kimliği doğrulanabilen cihaza kalıcı izin verilebilir.
                if (a.known || a.web) Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Checkbox) { always = !always }.heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(always, null, Modifier.padding(horizontal = 10.dp)); Text(stringResource(if (a.web) R.string.drop_stay else R.string.near_trust), color = ak.text, fontSize = 15.sp, lineHeight = 20.sp) }
            }
        },
    )
}
