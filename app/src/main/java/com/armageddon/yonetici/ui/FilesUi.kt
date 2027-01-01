package com.armageddon.yonetici.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Category
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Finder
import com.armageddon.yonetici.data.FolderGrants
import com.armageddon.yonetici.data.Sort
import com.armageddon.yonetici.data.SortBy
import com.armageddon.yonetici.data.Trash
import com.armageddon.yonetici.data.mimeOf
import com.armageddon.yonetici.data.sortItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

class FileMenu(val open: (FileItem, List<FileItem>) -> Unit, val more: (FileItem) -> Unit)
val LocalFileMenu = compositionLocalOf { FileMenu({ _, _ -> }, {}) }

fun uriOf(c: android.content.Context, path: String) = FileProvider.getUriForFile(c, c.packageName + ".files", File(path))

/** Only the explicit local file is granted temporarily, including on Android OEM choosers. */
internal fun externalViewIntent(c: android.content.Context, path: String): Intent {
    val uri = uriOf(c, path)
    val type = if (File(path).extension.equals("pdf", ignoreCase = true)) "application/pdf" else mimeOf(path)
    return Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = android.content.ClipData.newRawUri(null, uri)
    }
}

fun openExternal(c: android.content.Context, path: String): Boolean = try {
    val target = externalViewIntent(c, path)
    if (target.resolveActivity(c.packageManager) == null) false
    else {
        val chooser = Intent.createChooser(target, c.getString(R.string.open_with)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = target.clipData
            if (Bio.activity(c) == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        c.startActivity(chooser)
        true
    }
} catch (e: ActivityNotFoundException) { false } catch (e: IllegalArgumentException) { false } catch (e: SecurityException) { false }

fun share(c: android.content.Context, items: List<FileItem>): Boolean = try {
    val uris = ArrayList(items.filter { !it.isDir }.map { uriOf(c, it.path) })
    val types = items.map { mimeOf(it.name) }.distinct()
    val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    i.type = types.singleOrNull() ?: "*/*"
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    i.clipData = android.content.ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
    c.startActivity(Intent.createChooser(i, null)); true
} catch (e: Exception) { false }

/** Seçim açıkken üst çubuk; her listede aynıdır. */
@Composable
fun SelectionTop(vm: Vm, all: List<FileItem>) {
    val sel = vm.selection.values.toList()
    val n = sel.size
    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Ic(Icons.Rounded.Close, stringResource(R.string.close_selection), { vm.clearSelection() })
        Text(stringResource(R.string.n_selected, n), Modifier.weight(1f).padding(start = 6.dp), color = ak.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        val every = all.isNotEmpty() && all.all { it.path in vm.selection }
        Text(stringResource(if (every) R.string.select_none else R.string.select_all), Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { if (every) vm.clearSelection() else vm.selectAll(all) }.padding(14.dp), color = ak.blueText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun RowActionItem(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier, tint: Color = ak.text, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
) {
    val c = if (enabled) tint else ak.dim.copy(alpha = .5f)
    Icon(icon, null, Modifier.size(24.dp), tint = c)
    Text(label, color = c, fontSize = capped(13), lineHeight = capped(15), textAlign = TextAlign.Center, maxLines = 2)
}

@Composable
fun SelectionBar(vm: Vm) {
    val sel = vm.selection.values.toList()
    val any = sel.isNotEmpty()
    var more by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(ak.bar).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 8.dp)) {
        val m = Modifier.weight(1f)
        RowActionItem(Icons.Outlined.ContentCopy, stringResource(R.string.copy), any, m) { vm.toClipboard(sel, false) }
        RowActionItem(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.move), any, m) { vm.toClipboard(sel, true) }
        RowActionItem(Icons.Outlined.Delete, stringResource(R.string.delete), any, m, Danger) { vm.delete(sel) }
        RowActionItem(Icons.Outlined.Edit, stringResource(R.string.rename), any, m) { if (sel.size == 1) vm.dialog = Dialog.Rename(sel[0]) else vm.open(Screen.BatchRename(sel)) }
        Box(m) {
            RowActionItem(Icons.Rounded.MoreVert, stringResource(R.string.more), any, Modifier.fillMaxWidth()) { more = true }
            DropdownMenu(more, { more = false }) {
                moreActions(vm, sel).forEach { a -> DropdownMenuItem({ Text(stringResource(a.label), fontSize = 16.sp) }, { more = false; a.run() }, leadingIcon = { Icon(a.icon, null, tint = ak.dim) }) }
            }
        }
    }
}

@Composable
fun FileList(vm: Vm, items: List<FileItem>, grid: Boolean, listState: LazyListState, gridState: LazyGridState, bottom: Int = 90, sub: @Composable (FileItem) -> String = { meta(it) }) {
    val menu = LocalFileMenu.current
    val click: (FileItem) -> Unit = { if (vm.selecting) vm.toggle(it) else menu.open(it, items) }
    if (grid) LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), gridState, PaddingValues(start = 10.dp, end = 10.dp, bottom = bottom.dp)) {
        items(items, key = { it.path }) { f -> FileCell(f, vm.selecting, f.path in vm.selection, { click(f) }, { vm.toggle(f) }) }
    } else LazyColumn(Modifier.fillMaxSize(), listState, PaddingValues(bottom = bottom.dp)) {
        items(items, key = { it.path }) { f -> FileRow(f, vm.selecting, f.path in vm.selection, { click(f) }, { vm.toggle(f) }, { menu.more(f) }, sub(f)) }
    }
}

@Composable
private fun ViewToggle(vm: Vm, grid: Boolean) {
    @Composable fun b(on: Boolean, icon: ImageVector, label: String, go: () -> Unit) = Box(
        Modifier.size(48.dp).selectable(on, role = Role.RadioButton, onClick = go), contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(if (on) ak.blue.copy(alpha = .25f) else ak.card), contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(22.dp), tint = if (on) ak.blueText else ak.dim) } }
    b(!grid, Icons.AutoMirrored.Rounded.List, stringResource(R.string.view_list)) { vm.prefs.update { it.copy(grid = false) } }
    b(grid, Icons.Rounded.GridView, stringResource(R.string.view_grid)) { vm.prefs.update { it.copy(grid = true) } }
}

@Composable
fun BrowserScreen(vm: Vm) {
    val tab = vm.tabs.getOrNull(vm.tabIndex) ?: return
    val s by vm.prefs.state.collectAsState()
    val version by vm.ops.version.collectAsState()
    val path = tab.path
    var loaded by remember { mutableStateOf<Pair<String, List<FileItem>?>?>(null) }
    LaunchedEffect(path, version, s.sort, s.showHidden) {
        loaded = path to withContext(Dispatchers.IO) {
            try { File(path).listFiles() } catch (_: SecurityException) { null }?.filter { !Trash.isManagedFolder(it.name) && (s.showHidden || !it.name.startsWith(".")) }?.map { FileItem.from(it) }?.let { sortItems(it, s.sort) }
        }
    }
    val items = loaded?.takeIf { it.first == path }
    val list = items?.second.orEmpty()
    val vol = vm.volumes.filter { path == it.root || path.startsWith(it.root + "/") }.maxByOrNull { it.root.length }
    val relative = vol?.let { path.removePrefix(it.root + "/") }
    val restricted = android.os.Build.VERSION.SDK_INT >= 30 &&
        relative != null && FolderGrants.restricted(relative)
    var showAccess by rememberSaveable(path) { mutableStateOf(false) }
    val needsAccess = restricted && items != null &&
        (items.second == null || (FolderGrants.atRoot(relative.orEmpty()) && list.isEmpty()))
    if ((needsAccess || showAccess) && restricted) {
        key(path) {
            RestrictedFolder(vm, relative, if (vol.root == vm.internalRoot) "primary" else File(vol.root).name) {
                if (needsAccess) vm.back() else showAccess = false
            }
        }
        return
    }
    val offerAccess = restricted && !vm.selecting && FolderGrants.atRoot(relative.orEmpty())
    var menu by remember { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }

    if (LocalTv.current) {
        val root = vol?.root ?: vm.internalRoot
        val crumb = listOf(vol?.let { volumeName(it) } ?: root) + path.removePrefix(root).split('/').filter { it.isNotEmpty() }
        Column(Modifier.fillMaxSize()) {
            if (offerAccess) TextBtn(stringResource(R.string.restricted_access), { showAccess = true })
            TvFiles(vm, path, if (path == root) crumb[0] else File(path).name, if (path == root) null else crumb.joinToString("  ›  "), items != null, items?.second, stringResource(if (items != null && items.second == null) R.string.cannot_open_folder else R.string.empty_folder), path)
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (vm.selecting) SelectionTop(vm, list)
        else TopBar(if (vol != null && path == vol.root) stringResource(R.string.folders) else File(path).name, { vm.back() }) {
            Ic(Icons.Rounded.Search, stringResource(R.string.search), { vm.open(Screen.Search) })
            Box {
                Ic(Icons.Rounded.MoreVert, stringResource(R.string.more), { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun it(l: Int, f: () -> Unit) = DropdownMenuItem({ Text(stringResource(l), fontSize = 16.sp) }, { menu = false; f() })
                    it(R.string.select) { vm.startSelecting() }
                    it(R.string.sort) { vm.dialog = Dialog.SortMenu }
                    it(R.string.new_tab) { vm.newTab(vol?.root ?: vm.internalRoot) }
                    if (!restricted && vm.clip == null && vm.placeJob == null && vm.extractJob == null) it(R.string.ft_dual_pane) { vm.open(Screen.DualPane(path)) }
                    it(R.string.ft_operation_history) { vm.open(Screen.OperationHistory) }
                    it(if (path in s.favorites) R.string.unfavorite else R.string.favorite_folder) { vm.prefs.toggleFavorite(path) }
                    it(if (s.showHidden) R.string.hide_hidden else R.string.show_hidden) { vm.prefs.update { it.copy(showHidden = !it.showHidden) } }
                }
            }
        }
        if (vm.tabs.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.tabs.forEachIndexed { i, t ->
                val on = i == vm.tabIndex
                val name = vm.volumes.firstOrNull { it.root == t.path }?.let { volumeName(it) } ?: File(t.path).name
                Row(Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) ak.cardHi else ak.card).selectable(on, role = Role.Tab) { vm.tabIndex = i; vm.clearSelection() }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.padding(vertical = 11.dp), color = if (on) ak.blueText else ak.dim, fontSize = 15.sp, maxLines = 1)
                    Box(Modifier.size(44.dp).clickable(role = Role.Button) { vm.closeTab(i) }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, stringResource(R.string.close_tab, name), Modifier.size(18.dp), tint = ak.dim) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val scroll = rememberScrollState()
            LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
            Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                val root = vol?.root ?: vm.internalRoot
                val parts = path.removePrefix(root).split('/').filter { it.isNotEmpty() }
                Crumb(vol?.let { volumeName(it) } ?: root, parts.isEmpty()) { vm.openFolder(root) }
                parts.forEachIndexed { i, p -> Text("›", color = ak.dim, fontSize = 18.sp); Crumb(p, i == parts.lastIndex) { vm.openFolder(root + "/" + parts.take(i + 1).joinToString("/")) } }
            }
            ViewToggle(vm, s.grid)
        }
        if (offerAccess) TextBtn(stringResource(R.string.restricted_access), { showAccess = true })
        if (relative == "Android" && android.os.Build.VERSION.SDK_INT >= 30 && !vm.selecting) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (child in listOf("data", "obb")) {
                    androidx.compose.material3.OutlinedButton(onClick = { vm.openFolder(File(path, child).path) }) {
                        Text("Android/$child")
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                items == null -> {}
                items.second == null -> Empty(Icons.Outlined.FolderOpen, stringResource(R.string.cannot_open_folder), stringResource(if (path.contains("/Android/")) R.string.android_data_blocked else R.string.folder_gone))
                list.isEmpty() -> Empty(Icons.Outlined.FolderOpen, stringResource(R.string.empty_folder))
                else -> FileList(vm, list, s.grid, vm.listStates.getOrPut(path) { LazyListState() }, vm.gridStates.getOrPut(path) { LazyGridState() })
            }
            if (!vm.selecting && vm.clip == null && vm.extractJob == null && vm.placeJob == null && items?.second != null) Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp)) {
                FloatingActionButton({ add = true }, shape = CircleShape, containerColor = Color(0xFF0E5FE6), contentColor = Color.White) { Icon(Icons.Rounded.Add, stringResource(R.string.create), Modifier.size(30.dp)) }
                DropdownMenu(add, { add = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.new_folder), fontSize = 16.sp) }, { add = false; vm.dialog = Dialog.NewFolder(path) })
                    DropdownMenuItem({ Text(stringResource(R.string.new_file), fontSize = 16.sp) }, { add = false; vm.dialog = Dialog.NewFile(path) })
                }
            }
        }
        if (vm.selecting) SelectionBar(vm)
        BrowserBars(vm, path)
    }
}

/** Yapıştırma veya "buraya çıkar" bekliyorsa görünen çubuk. */
@Composable
fun BrowserBars(vm: Vm, path: String) {
    val job = vm.extractJob; val place = vm.placeJob
    if (place != null) ActionBar(stringResource(place.text), stringResource(R.string.use_here), { vm.placeJob = null }) { place.run(path) }
    else if (job != null) ActionBar(stringResource(R.string.pick_place), stringResource(R.string.extract_here), { vm.extractJob = null }) { vm.extract(job, File(path), null) }
    else vm.clip?.let { PasteBar(it.files.size, it.cut, { vm.clip = null }) { vm.paste(path) } }
}

@Composable
fun PasteBar(n: Int, cut: Boolean, onCancel: () -> Unit, onPaste: () -> Unit) =
    ActionBar(pluralStringResource(if (cut) R.plurals.clip_move else R.plurals.clip_copy, n, n), stringResource(R.string.paste), onCancel, onPaste)

@Composable
fun ActionBar(text: String, ok: String, onCancel: () -> Unit, onOk: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(ak.cardHi).navigationBarsPadding().padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f), color = ak.text, fontSize = 15.sp)
    TextBtn(stringResource(R.string.cancel), onCancel)
    MainBtn(ok, onOk)
}

@Composable
fun Crumb(text: String, last: Boolean, onClick: () -> Unit) =
    Text(text, Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 13.dp), color = if (last) ak.text else ak.dim, fontSize = 16.sp, maxLines = 1)

@Composable
fun categoryName(c: Category) = stringResource(when (c) {
    Category.IMAGES -> R.string.images; Category.VIDEOS -> R.string.videos; Category.AUDIO -> R.string.music; Category.DOCS -> R.string.documents
    Category.DOWNLOADS -> R.string.downloads; Category.ZIP -> R.string.zip; Category.APK -> R.string.apks; Category.LARGE -> R.string.large_files; Category.RECENT -> R.string.recent_files
})

/** Kategori, son dosyalar, büyük dosyalar ve favoriler için ortak liste. */
private sealed interface FilesLoad {
    data object Loading : FilesLoad
    data class Ready(val items: List<FileItem>) : FilesLoad
    data class Error(val timeout: Boolean) : FilesLoad
}

@Composable
fun FilesScreen(vm: Vm, title: String, key: Any, canSort: Boolean, emptyText: String?, load: suspend () -> List<FileItem>) {
    val version by vm.ops.version.collectAsState()
    val s by vm.prefs.state.collectAsState()
    var sort by remember { mutableStateOf<Sort?>(null) }
    var menu by remember { mutableStateOf(false) }
    var retry by remember(key) { mutableStateOf(0) }
    // Replacing the key creates a fresh loading state; stale results cannot overwrite a newer retry.
    val loaded by produceState<FilesLoad>(FilesLoad.Loading, key, version, if (key == "fav") s.favorites else null, retry) {
        value = FilesLoad.Loading
        value = try {
            val data = withContext(Dispatchers.IO) { load() }
            FilesLoad.Ready(data)
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            FilesLoad.Error(true)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            FilesLoad.Error(false)
        }
    }
    val raw = (loaded as? FilesLoad.Ready)?.items
    val list = remember(raw, sort) { raw?.let { r -> sort?.let { sortItems(r, it) } ?: r } }
    val error = loaded as? FilesLoad.Error
    val failure = error?.let { stringResource(if (it.timeout) R.string.fui2_files_timeout else R.string.fui2_files_error) }
    val retryAction: (() -> Unit)? = if (error != null) ({ vm.clearSelection(); retry++ }) else null
    if (LocalTv.current) {
        TvFiles(vm, "$key", title, null, loaded != FilesLoad.Loading, list, failure ?: emptyText ?: stringResource(R.string.nothing_here), null,
            loadingText = stringResource(R.string.fui2_files_loading), onRetry = retryAction)
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (vm.selecting) SelectionTop(vm, list.orEmpty())
        else TopBar(title, { vm.back() }) {
            if (canSort) Box {
                Ic(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort), { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    listOf(R.string.sort_newest to Sort(SortBy.DATE, true), R.string.sort_oldest to Sort(SortBy.DATE), R.string.sort_largest to Sort(SortBy.SIZE, true), R.string.sort_az to Sort(SortBy.NAME)).forEach { (l, o) ->
                        DropdownMenuItem({ Text(stringResource(l), fontSize = 16.sp) }, { menu = false; sort = o })
                    }
                }
            }
            ViewToggle(vm, s.grid)
        }
        Box(Modifier.weight(1f)) {
            when {
                error != null -> Empty(Icons.Outlined.FolderOpen, failure ?: stringResource(R.string.fui2_files_error), stringResource(R.string.fui2_files_retry_tip)) {
                    MainBtn(stringResource(R.string.fui2_files_retry), { retryAction?.invoke() })
                }
                list == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                    Text(stringResource(R.string.fui2_files_loading), color = ak.dim, fontWeight = FontWeight.Medium)
                }
                list.isEmpty() -> Empty(if (key == "fav") Icons.Rounded.StarBorder else Icons.Outlined.FolderOpen, stringResource(R.string.nothing_here), emptyText)
                else -> FileList(vm, list, s.grid, vm.listStates.getOrPut("$key") { LazyListState() }, vm.gridStates.getOrPut("$key") { LazyGridState() }, 24)
            }
        }
        if (vm.selecting) SelectionBar(vm)
    }
}

@Composable
fun SearchScreen(vm: Vm) {
    var q by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(0) }
    val hits = remember { mutableStateListOf<FileItem>() }
    var busy by remember { mutableStateOf(false) }
    val version by vm.ops.version.collectAsState()
    val s by vm.prefs.state.collectAsState()
    val focus = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    LaunchedEffect(Unit) { if (q.isEmpty()) runCatching { focus.requestFocus() } }
    LaunchedEffect(q, version, s.showHidden) {
        if (q.isBlank()) { hits.clear(); busy = false; return@LaunchedEffect }
        delay(280)
        busy = true
        hits.clear()
        val roots = vm.roots.map { File(it) }
        withContext(Dispatchers.IO) {
            val buf = ArrayList<FileItem>()
            var last = System.nanoTime()
            suspend fun flush() { val c = buf.toList(); buf.clear(); withContext(Dispatchers.Main) { hits.addAll(c) } }
            val found = java.util.concurrent.LinkedBlockingQueue<FileItem>()
            val ctx = this
            var n = 0
            val t = Thread { Finder.search(roots, q, s.showHidden, { ctx.isActive }) { found.add(it); ++n < 2000 } }.apply { start() }
            while (isActive && (t.isAlive || found.isNotEmpty())) {
                found.poll(40, java.util.concurrent.TimeUnit.MILLISECONDS)?.let { buf += it }
                found.drainTo(buf)
                if (buf.isNotEmpty() && (System.nanoTime() - last > 120_000_000 || !t.isAlive)) { last = System.nanoTime(); flush() }
            }
            flush()
        }
        busy = false
    }
    val list = when (mode) {
        1 -> hits.filter { !it.isDir }
        2 -> hits.filter { it.isDir }
        3 -> hits.filter { it.kind == com.armageddon.yonetici.data.Kind.APK }
        4 -> hits.filter { it.kind == com.armageddon.yonetici.data.Kind.IMAGE }
        5 -> hits.filter { it.kind == com.armageddon.yonetici.data.Kind.VIDEO }
        6 -> hits.filter { it.kind == com.armageddon.yonetici.data.Kind.ZIP }
        7 -> hits.filter { it.size >= 100L * 1024 * 1024 }
        else -> hits.toList()
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        if (vm.selecting) SelectionTop(vm, list)
        else Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 14.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), { vm.back() })
            Row(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(ak.card).heightIn(min = 52.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = ak.blueText)
                Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (q.isEmpty()) Text(stringResource(R.string.search_hint), color = ak.dim, fontSize = 17.sp, maxLines = 1)
                    BasicTextField(q, { q = it }, Modifier.fillMaxWidth().tvEdit().focusRequester(focus), textStyle = TextStyle(ak.text, 17.sp), cursorBrush = SolidColor(ak.blueText), singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { fm.clearFocus() }))
                }
                if (q.isNotEmpty()) Ic(Icons.Rounded.Close, stringResource(R.string.clear), { q = "" })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.all, R.string.files, R.string.folders, R.string.apks, R.string.images, R.string.videos, R.string.zip, R.string.at_least_100).forEachIndexed { i, l ->
                val on = mode == i
                Text(stringResource(l), Modifier.clip(RoundedCornerShape(22.dp)).background(if (on) ak.blue.copy(alpha = .28f) else ak.card).selectable(on, role = Role.RadioButton) { mode = i }.padding(horizontal = 20.dp, vertical = 12.dp), color = if (on) ak.text else ak.dim, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
            Spacer(Modifier.width(4.dp))
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterVertically).size(22.dp), strokeWidth = 2.dp)
        }
        Box(Modifier.weight(1f)) {
            if (q.isNotBlank() && !busy && list.isEmpty()) Empty(Icons.Rounded.Search, stringResource(R.string.no_results, q), stringResource(R.string.no_results_tip))
            else FileList(vm, list, false, vm.listStates.getOrPut("search") { LazyListState() }, remember { LazyGridState() }, 24)
        }
        if (vm.selecting) SelectionBar(vm)
    }
}
