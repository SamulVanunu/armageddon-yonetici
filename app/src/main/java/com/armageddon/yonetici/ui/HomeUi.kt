package com.armageddon.yonetici.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Category
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Volume
import com.armageddon.yonetici.data.VolumeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Shortcut(val id: String, val label: Int, val icon: ImageVector, val tint: Color, val go: (Vm) -> Unit)

val quick = listOf(
    Shortcut("images", R.string.images, Icons.Rounded.Image, Color(0xFF4B53FF)) { it.open(Screen.Files(Category.IMAGES)) },
    Shortcut("videos", R.string.videos, Icons.Rounded.VideoLibrary, Color(0xFF9A4DFF)) { it.open(Screen.Files(Category.VIDEOS)) },
    Shortcut("music", R.string.music, Icons.Rounded.MusicNote, Color(0xFF16A9E8)) { it.open(Screen.Files(Category.AUDIO)) },
    Shortcut("documents", R.string.documents, Icons.Rounded.Description, Color(0xFF3692FF)) { it.open(Screen.Files(Category.DOCS)) },
    Shortcut("downloads", R.string.downloads, Icons.Rounded.Download, Color(0xFF2C95FF)) { it.openFolder(it.internalRoot + "/Download") },
    Shortcut("zip", R.string.zip, Icons.Rounded.FolderZip, Color(0xFF3C83FF)) { it.open(Screen.Files(Category.ZIP)) },
)
val allShortcuts = quick + listOf(
    Shortcut("pdf_tools", R.string.pdf_tools, Icons.Rounded.PictureAsPdf, Color(0xFFE65D65)) { it.dialog = Dialog.PdfTools },
    Shortcut("dual_pane", R.string.ft_dual_pane, Icons.Rounded.ViewColumn, Color(0xFF3692FF)) { it.open(Screen.DualPane(it.internalRoot)) },
    Shortcut("operation_history", R.string.ft_operation_history, Icons.Rounded.History, Color(0xFF3692FF)) { it.open(Screen.OperationHistory) },
    Shortcut("apps", R.string.apps, Icons.Rounded.Apps, Color(0xFF2FB56C)) { it.open(Screen.Apps) },
    Shortcut("near_short", R.string.near_short, Icons.Rounded.Sensors, Color(0xFF3F9CFF)) { it.outgoing = emptyList(); it.open(Screen.Nearby) },
    Shortcut("apks", R.string.apks, Icons.Rounded.Android, Color(0xFF4B8DF0)) { it.open(Screen.Files(Category.APK)) },
    Shortcut("recent", R.string.recent, Icons.Rounded.History, Color(0xFF3692FF)) { it.open(Screen.Files(Category.RECENT)) },
    Shortcut("favorites", R.string.favorites, Icons.Rounded.Star, Color(0xFFF2A73B)) { it.open(Screen.Favorites) },
    Shortcut("large_files", R.string.large_files, Icons.Rounded.DataUsage, Color(0xFFF2703B)) { it.open(Screen.Files(Category.LARGE)) },
    Shortcut("network", R.string.network, Icons.Rounded.Dns, Color(0xFF16A9E8)) { it.open(Screen.Network) },
    Shortcut("trash", R.string.trash, Icons.Rounded.Delete, Color(0xFF7D8BA6)) { it.open(Screen.TrashBin) },
)

@Composable
fun NavBar(tab: Tab, onTab: (Tab) -> Unit) {
    val a = ak
    val icons = listOf(Icons.Rounded.Home, Icons.Outlined.Category, Icons.Outlined.Analytics, Icons.Outlined.Lock, Icons.Outlined.Settings)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(a.bar)
            .drawBehind { drawLine(a.line, Offset.Zero, Offset(size.width, 0f), 2f) }.navigationBarsPadding().padding(horizontal = 4.dp),
    ) {
        Tab.entries.forEachIndexed { i, t ->
            val on = t == tab
            Column(
                Modifier.weight(1f).selectable(on, role = Role.Tab) { onTab(t) }
                    .drawBehind { if (on) { drawRect(Brush.verticalGradient(listOf(a.blue.copy(alpha = .22f), Color.Transparent))); drawLine(a.blue, Offset(size.width * .2f, 0f), Offset(size.width * .8f, 0f), 5f) } }
                    .heightIn(min = 64.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Icon(icons[i], null, Modifier.size(25.dp), tint = if (on) a.blueText else a.dim)
                Text(stringResource(t.label), color = if (on) a.blueText else a.dim, fontSize = capped(12, 1.1f), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun volumeName(v: Volume) = when (v.type) { VolumeType.INTERNAL -> stringResource(R.string.internal_storage); VolumeType.SD -> stringResource(R.string.sd_card); VolumeType.USB -> "USB" }

@Composable
fun HomeScreen(vm: Vm) {
    val version by vm.ops.version.collectAsState()
    val settings by vm.prefs.state.collectAsState()
    val recent by produceState(emptyList<FileItem>(), version, settings.showRecents) {
        value = if (settings.showRecents) withContext(Dispatchers.IO) { vm.app.media.query(Category.RECENT, 6) } else emptyList()
    }
    val menu = LocalFileMenu.current
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.watchVolumes() }
    Pull(vm.measuring, { vm.refreshStorage() }) { HomeContent(
        vm.volumes, recent, { vm.openFolder(it.root) }, { it.go(vm) }, { vm.open(Screen.Search) }, { vm.open(it) },
        { vm.open(Screen.Files(Category.RECENT)) }, { menu.open(it, recent) }, { menu.more(it) }, vm.measuring, { vm.refreshStorage() },
        homeItems(settings.homeOrder, false), settings.showRecents,
    ) {
        Column { val m = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp); UpdateCard(vm, m); TrashCard(vm, m) }
    } }
}

@Composable
fun HomeContent(
    volumes: List<Volume>, recent: List<FileItem>, onVolume: (Volume) -> Unit, onShortcut: (Shortcut) -> Unit, onSearch: () -> Unit, onScreen: (Screen) -> Unit,
    onAllRecent: () -> Unit, onFile: (FileItem) -> Unit, onMore: (FileItem) -> Unit, busy: Boolean = false, onRefresh: () -> Unit = {}, shortcuts: List<Shortcut> = quick, showRecents: Boolean = true, notice: @Composable () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Box {
                Mountains(Modifier.fillMaxWidth().height(250.dp), HomeFar, HomeNear, .82f, .46f)
                Column(Modifier.statusBarsPadding()) {
                    Row(Modifier.padding(start = 20.dp, end = 6.dp, top = 22.dp, bottom = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Logo(66.dp)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text("Armageddon", color = ak.text, fontSize = capped(22), lineHeight = capped(26), fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(stringResource(R.string.brand_second), color = ak.blueText, fontSize = 18.sp, lineHeight = 22.sp)
                        }
                        Ic(Icons.Rounded.Search, stringResource(R.string.search), onSearch)
                        Box {
                            Ic(Icons.Rounded.MoreVert, stringResource(R.string.more), { menu = true })
                            DropdownMenu(menu, { menu = false }) {
                                listOf(R.string.near to Screen.Nearby, R.string.favorites to Screen.Favorites, R.string.network to Screen.Network, R.string.trash to Screen.TrashBin, R.string.about to Screen.About).forEach { (l, s) ->
                                    DropdownMenuItem({ Text(stringResource(l), fontSize = 16.sp) }, { menu = false; onScreen(s) })
                                }
                            }
                        }
                    }
                    volumes.firstOrNull { it.type == VolumeType.INTERNAL }?.let { v ->
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp), { onVolume(v) }) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                CardIcon(44.dp)
                                Column(Modifier.padding(start = 22.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(volumeName(v), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                                            Text("${size(v.used)} / ${size(v.total)}", Modifier.padding(top = 3.dp, bottom = 8.dp), color = ak.dim, fontSize = 16.sp)
                                        }
                                        RefreshBtn(busy, onRefresh)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) { Bar(v.fraction, Modifier.weight(1f)); Text(percent(v.fraction), Modifier.padding(start = 14.dp), fontSize = 15.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }
        items(volumes.filter { it.type != VolumeType.INTERNAL }.chunked(2)) { pair ->
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { v ->
                    Card(Modifier.weight(1f), { onVolume(v) }) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CardIcon(26.dp)
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(volumeName(v), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                    Text("${size(v.used)} / ${size(v.total)}", color = ak.dim, fontSize = 13.sp, maxLines = 2)
                                }
                            }
                            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Bar(v.fraction, Modifier.weight(1f), 7.dp); Text(percent(v.fraction), Modifier.padding(start = 10.dp), fontSize = 13.sp) }
                        }
                    }
                }
                if (pair.size == 1 && volumes.size > 2) Spacer(Modifier.weight(1f))
            }
        }
        item { notice(); Spacer(Modifier.height(10.dp)); SectionTitle(stringResource(R.string.quick_access)) }
        items(shortcuts.chunked(3)) { ShortcutRow(it, onShortcut) }
        if (!showRecents) return@LazyColumn
        item { Spacer(Modifier.height(6.dp)); SectionTitle(stringResource(R.string.recent_files), if (recent.isEmpty()) null else stringResource(R.string.all), onAllRecent) }
        if (recent.isEmpty()) item { Text(stringResource(R.string.no_recent), Modifier.padding(horizontal = 20.dp), color = ak.dim, fontSize = 15.sp) }
        items(recent, key = { it.path }) { f -> FileRow(f, false, false, { onFile(f) }, { onMore(f) }, { onMore(f) }) }
    }
}

@Composable
private fun ShortcutRow(row: List<Shortcut>, onShortcut: (Shortcut) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { s ->
            Card(Modifier.weight(1f), { onShortcut(s) }) {
                Column(Modifier.fillMaxWidth().heightIn(min = 86.dp).padding(horizontal = 6.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    Icon(s.icon, null, Modifier.size(32.dp), tint = s.tint)
                    Text(stringResource(s.label), fontSize = capped(14), lineHeight = capped(17), fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun CategoriesScreen(vm: Vm) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
    item { TopBar(stringResource(R.string.tab_categories), null) { Ic(Icons.Rounded.Search, stringResource(R.string.search), { vm.open(Screen.Search) }) } }
    items(allShortcuts.chunked(3)) { row -> ShortcutRow(row) { it.go(vm) } }
}
