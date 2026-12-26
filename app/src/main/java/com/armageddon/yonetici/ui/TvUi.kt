package com.armageddon.yonetici.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MobileScreenShare
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Archives
import com.armageddon.yonetici.data.Category
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.data.Subtitles
import com.armageddon.yonetici.data.Volume
import com.armageddon.yonetici.data.VolumeType
import com.armageddon.yonetici.data.Watched
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

private class RailItem(val label: Int, val icon: ImageVector, val go: (Vm) -> Unit)
private val rail = listOf(
    RailItem(R.string.tab_home, Icons.Outlined.Home) { it.tvGo(Tab.HOME) },
    RailItem(R.string.files, Icons.Outlined.Folder) { it.tvGo(Tab.HOME); it.openFolder(it.internalRoot) },
    RailItem(R.string.videos, Icons.Outlined.SmartDisplay) { it.tvGo(Tab.HOME, Screen.Files(Category.VIDEOS)) },
    RailItem(R.string.install_apk, Icons.Outlined.Android) { it.tvGo(Tab.HOME, Screen.Files(Category.APK)) },
    RailItem(R.string.network, Icons.Outlined.Lan) { it.tvGo(Tab.HOME, Screen.Network) },
    RailItem(R.string.receive_from_phone, Icons.Outlined.MobileScreenShare) { it.tvGo(Tab.HOME, Screen.Receive) },
    RailItem(R.string.tab_vault, Icons.Outlined.Lock) { it.tvGo(Tab.VAULT) },
    RailItem(R.string.tab_settings, Icons.Outlined.Settings) { it.tvGo(Tab.SETTINGS) },
)
private fun railIndex(vm: Vm): Int = when (val s = vm.stack.getOrNull(1)) {
    null -> when (vm.tab) { Tab.VAULT -> 6; Tab.SETTINGS -> 7; else -> 0 }
    Screen.Browser -> 1
    is Screen.Files -> when (s.cat) { Category.VIDEOS -> 2; Category.APK -> 3; else -> 0 }
    Screen.Network, is Screen.Remote -> 4
    Screen.Receive -> 5
    else -> if (vm.tab == Tab.SETTINGS) 7 else 0
}

/** TV çerçevesi: solda menü, sağda içerik. Görüntüleyiciler bunun dışında tam ekran açılır. */
@Composable
fun TvFrame(vm: Vm, content: @Composable () -> Unit) {
    val index = railIndex(vm)
    val home = vm.screen == Screen.Main && vm.tab == Tab.HOME
    var railFocus by remember { mutableStateOf(false) }
    var hasFocus by remember { mutableStateOf(false) }
    val body = remember { FocusRequester() }
    val sel = remember { FocusRequester() }
    val key = Triple(vm.screen, vm.tab, vm.vaultOpen)
    // Ekran değişince kumanda içeriğin ilk öğesinden başlasın.
    LaunchedEffect(key) {
        hasFocus = false
        repeat(40) { if (hasFocus) return@LaunchedEffect; delay(60); runCatching { body.requestFocus() } }
    }
    Box(Modifier.fillMaxSize()) {
        if (home) TvMountains(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(158.dp))
        Box(Modifier.fillMaxSize().padding(start = if (home) 201.dp else 84.dp).focusRequester(body).onFocusChanged { hasFocus = it.hasFocus }.focusGroup()) { content() }
        val open = home || railFocus
        val w by animateDpAsState(if (open) 201.dp else 84.dp, label = "menu")
        Column(
            Modifier.fillMaxHeight().width(w).then(if (home) Modifier else Modifier.background(if (railFocus) ak.card else ak.bg))
                // İçerikten sola geçince menüdeki açık bölüme; imleçli kumandadan tuşa dönünce içeriğe git.
                .focusProperties { onEnter = { runCatching { if (hasFocus) sel.requestFocus() else body.requestFocus() } } }.onFocusChanged { railFocus = it.hasFocus }.focusGroup()
                .verticalScroll(rememberScrollState()).padding(start = if (open) 34.dp else 28.dp, end = 10.dp, top = 28.dp, bottom = 20.dp),
        ) {
            Row(Modifier.padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(36.dp)
                if (open) Column(Modifier.padding(start = 9.dp)) {
                    Text("Armageddon", color = ak.text, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(stringResource(R.string.brand_second), color = ak.blueText, fontSize = 13.sp, lineHeight = 16.sp)
                }
            }
            rail.forEachIndexed { i, r ->
                val on = i == index
                Row(
                    Modifier.fillMaxWidth().then(if (on) Modifier.focusRequester(sel) else Modifier).clip(RoundedCornerShape(12.dp)).background(if (on) Color(0xFF12203D).copy(alpha = if (ak.dark) 1f else .12f) else Color.Transparent)
                        .selectable(on, role = Role.Tab) { r.go(vm) }.heightIn(min = 45.dp).padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(r.icon, if (open) null else stringResource(r.label), Modifier.size(22.dp), tint = if (on) ak.blueText else ak.dim)
                    if (open) Text(stringResource(r.label), Modifier.padding(start = 13.dp), color = if (on) ak.blueText else ak.text, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Zayıf kutular için ışıksız, iki düz katman. */
@Composable
private fun TvMountains(modifier: Modifier) {
    val dark = ak.dark
    Canvas(modifier) {
        fun layer(c: Color, vararg y: Float) = drawPath(Path().apply { moveTo(0f, size.height); y.forEachIndexed { i, v -> lineTo(size.width * i / (y.size - 1), size.height * v) }; lineTo(size.width, size.height); close() }, c)
        layer(if (dark) Color(0xFF0A1838) else Color(0xFFD3E2FA), .81f, .62f, .72f, .44f, .64f, .4f, .6f, .29f, .53f, .19f, .5f, .28f, .46f)
        layer(if (dark) Color(0xFF0F2658) else Color(0xFFB9D0F5), .93f, .79f, .89f, .7f, .88f, .66f, .84f, .53f, .76f, .59f, .71f)
    }
}

@Composable
fun TvHome(vm: Vm) {
    val version by vm.ops.version.collectAsState()
    LaunchedEffect(Unit) { vm.watchVolumes() }
    val watched by produceState(emptyList<Watched>(), version, vm.screen) { value = withContext(Dispatchers.IO) { vm.app.watch.recent(12) } }
    val recent by produceState(emptyList<FileItem>(), version) { value = withContext(Dispatchers.IO) { vm.app.media.query(Category.VIDEOS, 12) } }
    TvHomeContent(vm.volumes, watched, recent, { vm.openFolder(it.root) }, { vm.open(Screen.Player(listOf(it), 0)) }, { it.go(vm) }, { vm.open(it) })
}

@Composable
fun TvHomeContent(volumes: List<Volume>, watched: List<Watched>, recent: List<FileItem>, onVolume: (Volume) -> Unit, onPlay: (String) -> Unit, onShortcut: (Shortcut) -> Unit, onScreen: (Screen) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 30.dp, bottom = 34.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(15.dp), contentPadding = PaddingValues(start = 18.dp, end = 36.dp)) {
            items(volumes, key = { it.root }) { v ->
                Card(Modifier.width(if (volumes.size > 2) 300.dp else 345.dp), { onVolume(v) }) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Row { Text(volumeName(v), Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1); Text(stringResource(R.string.free_space, size(v.free)), color = ak.dim, fontSize = 14.sp) }
                        Bar(v.fraction, Modifier.fillMaxWidth().padding(top = 11.dp), 8.dp)
                        Text("${size(v.used)} / ${size(v.total)}", Modifier.padding(top = 7.dp), color = ak.dim, fontSize = 14.sp)
                    }
                }
            }
        }
        val cards = if (watched.isNotEmpty()) watched.map { Triple(it.path, it.fraction, left(it.left)) } else recent.map { Triple(it.path, -1f, size(it.size)) }
        if (cards.isNotEmpty()) {
            Text(stringResource(if (watched.isNotEmpty()) R.string.continue_watching else R.string.recent_videos), Modifier.padding(start = 18.dp, top = 20.dp, bottom = 10.dp), color = ak.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(start = 18.dp, end = 36.dp)) { items(cards, key = { it.first }) { VideoCard(it.first, it.second, it.third) { onPlay(it.first) } } }
        }
        Text(stringResource(R.string.quick_access), Modifier.padding(start = 18.dp, top = 20.dp, bottom = 10.dp), color = ak.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 18.dp, end = 36.dp)) {
            // Ağ zaten sol menüde.
            items(allShortcuts.filter { it.label !in listOf(R.string.videos, R.string.apks, R.string.network) }) { s -> Quick(s.icon, stringResource(s.label), s.tint) { onShortcut(s) } }
            item { Quick(Icons.Rounded.DataUsage, stringResource(R.string.tab_analysis), Color(0xFF3692FF)) { onScreen(Screen.Analysis) } }
            item { Quick(Icons.Rounded.Search, stringResource(R.string.search), Color(0xFF4DA3FF)) { onScreen(Screen.Search) } }
        }
    }
}

@Composable
private fun left(ms: Long): String { val m = (ms / 60_000).toInt().coerceAtLeast(1); return stringResource(R.string.min_left, m) }

@Composable
private fun Quick(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) = Card(Modifier, onClick) {
    Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(23.dp), tint = tint); Text(label, Modifier.padding(start = 11.dp, end = 4.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}

@Composable
private fun VideoCard(path: String, fraction: Float, sub: String, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    val on by i.collectIsFocusedAsState()
    val s = RoundedCornerShape(14.dp)
    Column(Modifier.width(222.dp).clip(s).background(if (on) TvBlue else ak.card).border(if (on) 3.dp else 1.dp, if (on) Color.White else ak.line, s).clickable(i, null, role = Role.Button, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().height(106.dp).background(ak.cardHi), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.SmartDisplay, null, Modifier.size(34.dp), tint = ak.dim)
            AsyncImage(ImageRequest.Builder(LocalContext.current).data(File(path)).size(480).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (fraction >= 0) Box(Modifier.fillMaxWidth().height(4.dp).background(ak.track)) { Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(Color(0xFF7CB9FF))) }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(File(path).name, color = if (on) Color.White else ak.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, Modifier.padding(top = 2.dp), color = if (on) Color(0xFFE3EEFF) else ak.dim, fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** TV'de klasörler ve kategoriler: solda liste, sağda seçili dosyanın önizlemesi ve işlemleri. */
@Composable
fun TvFiles(vm: Vm, key: String, title: String, crumb: String?, loaded: Boolean, items: List<FileItem>?, emptyText: String, folder: String?) {
    val list = items.orEmpty()
    val menu = LocalFileMenu.current
    var cur by remember(key) { mutableStateOf(vm.lastFocus[key]) }
    val f = list.firstOrNull { it.path == cur } ?: list.firstOrNull()
    val state = vm.listStates.getOrPut("tv$key") { LazyListState() }
    val row = remember { FocusRequester() }
    val panel = remember { FocusRequester() }
    val target = remember(key, loaded, list.isEmpty()) { list.firstOrNull { it.path == vm.lastFocus[key] }?.path ?: list.firstOrNull()?.path }
    LaunchedEffect(key, loaded, list.isEmpty()) {
        if (target == null) return@LaunchedEffect
        val i = list.indexOfFirst { it.path == target }
        if (i >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem(i)
        repeat(10) { delay(40); if (runCatching { row.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
    }
    var more by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 18.dp, end = 18.dp, top = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (crumb != null) Text(crumb, color = ak.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                    Text(if (vm.selecting) stringResource(R.string.n_selected, vm.selection.size) else title, color = ak.text, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Ic(Icons.Rounded.Search, stringResource(R.string.search), { vm.open(Screen.Search) })
                if (folder != null) {
                    if (vm.volumes.size > 1) Box {
                        var disks by remember { mutableStateOf(false) }
                        Ic(Icons.Outlined.Storage, stringResource(R.string.change_disk), { disks = true })
                        DropdownMenu(disks, { disks = false }) { vm.volumes.forEach { v -> DropdownMenuItem({ Text(volumeName(v), fontSize = 16.sp) }, { disks = false; vm.openFolder(v.root) }) } }
                    }
                    Ic(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort), { vm.dialog = Dialog.SortMenu })
                    Ic(Icons.Outlined.CreateNewFolder, stringResource(R.string.new_folder), { vm.dialog = Dialog.NewFolder(folder) })
                }
            }
            if (folder != null) Box(Modifier.padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp))) { BrowserBars(vm, folder) }
            Box(Modifier.weight(1f).padding(top = 8.dp)) {
                if (!loaded) CircularProgressIndicator(Modifier.align(Alignment.Center))
                else if (list.isEmpty()) Empty(Icons.Outlined.FolderOpen, emptyText)
                else LazyColumn(Modifier.fillMaxSize().focusRestorer().focusGroup(), state, PaddingValues(start = 3.dp, end = 3.dp, top = 3.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(list, key = { it.path }) { x ->
                        TvRow(x, vm.selecting, x.path in vm.selection, Modifier.then(if (x.path == target) Modifier.focusRequester(row) else Modifier)
                            .focusProperties { right = panel }.onFocusChanged { if (it.isFocused) { cur = x.path; vm.lastFocus[key] = x.path } }
                            .onPreviewKeyEvent { e -> if (e.key == Key.Menu && e.type == KeyEventType.KeyUp) { menu.more(x); true } else e.key == Key.Menu },
                            { if (vm.selecting) vm.toggle(x) else menu.open(x, list) }) { vm.toggle(x) }
                    }
                }
            }
        }
        if (f != null) Column(Modifier.width(258.dp).fillMaxHeight().background(if (ak.dark) Color(0xFF0B0F18) else ak.card).verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 30.dp, top = 30.dp, bottom = 24.dp)) {
            val sel = vm.selection.values.toList()
            if (!vm.selecting) Preview(f)
            Column(Modifier.padding(top = 12.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val on = if (vm.selecting) sel else listOf(f)
                PanelRow(Icons.Outlined.ContentCopy, stringResource(R.string.copy), Modifier.focusRequester(panel)) { vm.toClipboard(on, false) }
                PanelRow(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.move)) { vm.toClipboard(on, true) }
                if (!vm.selecting) PanelRow(Icons.Outlined.Edit, stringResource(R.string.rename_short)) { vm.dialog = Dialog.Rename(f) }
                PanelRow(Icons.Outlined.Delete, stringResource(R.string.delete), tint = if (ak.dark) Color(0xFFFF7F76) else Color(0xFFC62F25)) { vm.delete(on) }
                if (vm.selecting) {
                    PanelRow(Icons.Rounded.SelectAll, stringResource(R.string.select_all)) { vm.selectAll(list) }
                    PanelRow(Icons.Rounded.Close, stringResource(R.string.close_selection)) { vm.clearSelection() }
                    Box {
                        PanelRow(Icons.Rounded.MoreHoriz, stringResource(R.string.more)) { more = true }
                        DropdownMenu(more, { more = false }) { moreActions(vm, sel).forEach { a -> DropdownMenuItem({ Text(stringResource(a.label), fontSize = 16.sp) }, { more = false; a.run() }, leadingIcon = { Icon(a.icon, null, tint = ak.dim) }) } }
                    }
                } else {
                    PanelRow(Icons.Outlined.CheckBox, stringResource(R.string.select)) { vm.toggle(f) }
                    PanelRow(Icons.Rounded.MoreHoriz, stringResource(R.string.more)) { menu.more(f) }
                }
            }
            if (!vm.selecting) Text(stringResource(when { f.isDir -> R.string.tv_hint_folder; f.kind == Kind.VIDEO || f.kind == Kind.AUDIO -> R.string.tv_hint_play; f.kind == Kind.APK -> R.string.tv_hint_install; else -> R.string.tv_hint_open }), Modifier.padding(top = 14.dp), color = ak.dim, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun Preview(f: FileItem) {
    val visual = f.kind == Kind.IMAGE || f.kind == Kind.VIDEO
    Box(Modifier.fillMaxWidth().aspectRatio(1.78f).clip(RoundedCornerShape(11.dp)).background(ak.cardHi), contentAlignment = Alignment.Center) {
        if (visual) AsyncImage(ImageRequest.Builder(LocalContext.current).data(File(f.path)).size(480).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else FileIcon(f.name, f.isDir, null, 62.dp)
    }
    Text(f.name, Modifier.padding(top = 13.dp), color = ak.text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(meta(f), Modifier.padding(top = 3.dp), color = ak.dim, fontSize = 13.sp)
    if (f.kind == Kind.VIDEO) {
        val sub by produceState(false, f.path) { value = withContext(Dispatchers.IO) { Subtitles.find(f.file).isNotEmpty() } }
        if (sub) Text(stringResource(R.string.has_subtitles), color = ak.blueText, fontSize = 13.sp)
    }
}

@Composable
private fun PanelRow(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color? = null, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically,
) { Icon(icon, null, Modifier.size(20.dp), tint = tint ?: ak.dim); Text(label, Modifier.padding(start = 12.dp), color = tint ?: ak.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvRow(i: FileItem, selecting: Boolean, selected: Boolean, modifier: Modifier, onClick: () -> Unit, onLong: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val on by src.collectIsFocusedAsState()
    val s = RoundedCornerShape(12.dp)
    val state = stringResource(if (selected) R.string.selected else R.string.not_selected)
    Row(
        modifier.fillMaxWidth().clip(s).background(if (on) TvBlue else if (selected) ak.cardHi else Color.Transparent).then(if (on) Modifier.border(3.dp, Color.White, s) else Modifier)
            .combinedClickable(src, null, onLongClick = onLong, onClick = onClick).then(if (selecting) Modifier.semantics { stateDescription = state } else Modifier)
            .heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FileIcon(i.name, i.isDir, i.path, 35.dp)
        Text(i.name, Modifier.weight(1f).padding(horizontal = 15.dp), color = if (on) Color.White else ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        if (selecting) SelectDot(selected) else Text(if (i.isDir) meta(i).substringBefore(" •") else size(i.size), color = if (on) Color(0xFFE3EEFF) else ak.dim, fontSize = 14.sp, maxLines = 1)
    }
}

/** Telefondan dosya alma ekranı. Yalnız bu ekran açıkken dinlenir. */
@Composable
fun ReceiveScreen(vm: Vm) {
    val r = vm.app.receiver
    val s by r.state.collectAsState()
    val view = LocalView.current
    var place by remember { mutableStateOf(vm.volumes.firstOrNull { it.type == VolumeType.INTERNAL }) }
    var pick by remember { mutableStateOf(false) }
    LaunchedEffect(place) { r.dest = File(place?.root ?: vm.internalRoot, "Download") }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        Thread { runCatching { r.start() }.onFailure { vm.ops.say(vm.ops.errorText(it)) } }.start()
        onDispose { view.keepScreenOn = false; Thread { r.stop() }.start() }
    }
    if (pick) Choice(stringResource(R.string.save_place), vm.volumes.map { it to volumeName(it) }, place, { pick = false }) { place = it }
    ReceiveContent(s, place?.let { volumeName(it) }.orEmpty() + " › Download", { r.newCode() }) { pick = true }
}

@Composable
fun ReceiveContent(s: com.armageddon.yonetici.ops.ReceiveState, place: String, onCode: () -> Unit, onPlace: () -> Unit) {
    val tv = LocalTv.current
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 20.dp, top = if (tv) 30.dp else 50.dp, bottom = 28.dp)) {
            Text(stringResource(R.string.receive_title), color = ak.text, fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.receive_text), Modifier.padding(top = 6.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 22.sp)
            Row(Modifier.padding(top = 26.dp).semantics(true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                s.code.ifEmpty { "------" }.forEach { c -> Box(Modifier.size(60.dp, 80.dp).clip(RoundedCornerShape(14.dp)).background(ak.card).border(1.dp, ak.line, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Text("$c", color = ak.text, fontSize = 42.sp, fontWeight = FontWeight.SemiBold) } }
            }
            Text(stringResource(R.string.receive_code_note), Modifier.padding(top = 14.dp), color = ak.dim, fontSize = 14.sp)
            Text(if (s.address != null) stringResource(R.string.receive_address, s.address + if (s.port != com.armageddon.yonetici.ops.Receiver.PORT) ":" + s.port else "") else stringResource(R.string.no_wifi), Modifier.padding(top = 4.dp), color = ak.dim, fontSize = 14.sp)
            Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MainBtn(stringResource(R.string.new_code), onCode)
                Card(Modifier, onPlace) { Text(stringResource(R.string.save_to, place), Modifier.padding(horizontal = 20.dp, vertical = 14.dp), fontSize = 15.sp) }
            }
        }
        Column(Modifier.width(310.dp).fillMaxHeight().background(if (ak.dark) Color(0xFF0B0F18) else ak.card).padding(start = 22.dp, end = 34.dp, top = 34.dp)) {
            Text(stringResource(R.string.incoming), Modifier.padding(bottom = 8.dp), color = ak.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (s.files.isEmpty()) Text(stringResource(R.string.nothing_incoming), color = ak.dim, fontSize = 14.sp)
            LazyColumn(Modifier.weight(1f)) {
                items(s.files, key = { it.id }) { x ->
                    Column(Modifier.fillMaxWidth().tvStop().padding(vertical = 10.dp, horizontal = 4.dp)) {
                        Text(x.name, color = ak.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        val p = if (x.finished) 1f else if (x.size > 0) x.done.toFloat() / x.size else 0f
                        Box(Modifier.padding(vertical = 7.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(ak.track)) { Box(Modifier.fillMaxWidth(p).height(6.dp).background(if (x.finished) Color(0xFF3FC47F) else if (x.failed) Danger else ak.blue)) }
                        Text(when { x.finished -> stringResource(R.string.arrived, size(x.size)); x.failed -> stringResource(R.string.transfer_stopped); else -> "${size(x.done)} / ${size(x.size)}" }, color = ak.dim, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
