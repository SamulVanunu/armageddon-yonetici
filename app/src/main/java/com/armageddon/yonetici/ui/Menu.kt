package com.armageddon.yonetici.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Archives
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.extOf

class FileAction(val label: Int, val icon: ImageVector, val run: () -> Unit)

/** Tek dosyanın menüsü ile çoklu seçimin "Daha fazla" menüsü aynı listeyi kullanır. */
@Composable
fun moreActions(vm: Vm, items: List<FileItem>, inSheet: Boolean = false): List<FileAction> {
    val c = LocalContext.current
    val tv = LocalTv.current
    val fail = stringResource(R.string.no_app)
    val one = items.singleOrNull()
    val fav by vm.prefs.state.collectAsState()
    val files = items.isNotEmpty() && items.none { it.isDir }
    return buildList {
        if (one != null && !one.isDir) add(FileAction(R.string.open_with, Icons.AutoMirrored.Outlined.OpenInNew) {
            vm.clearSelection()
            val ext = extOf(one.name)
            if (ext == "apk" || ext in com.armageddon.yonetici.data.Backup.bundleExt) vm.dialog = Dialog.Install(one.file)
            else if (!openExternal(c, one.path)) vm.ops.say(fail)
        })
        if (one != null && one.isDir && !tv) add(FileAction(R.string.open_new_tab, Icons.Outlined.Tab) { if (vm.screen != Screen.Browser) vm.openFolder(one.path) else vm.newTab(one.path) })
        if (files && !inSheet && !tv) add(FileAction(R.string.share, Icons.Outlined.Share) { if (!share(c, items)) vm.ops.say(fail) })
        add(FileAction(R.string.near_send, Icons.Rounded.Sensors) { vm.near(items) })
        add(FileAction(R.string.to_server, Icons.Outlined.Dns) { vm.toCloud(items) })
        if (one != null && vm.screen != Screen.Browser) add(FileAction(R.string.show_in_folder, Icons.Outlined.FolderOpen) { one.file.parent?.let { vm.openFolder(it) } })
        if (one == null || !Archives.canOpen(one.name)) if (!(inSheet && one?.isDir == true && !tv)) add(FileAction(R.string.compress, Icons.Outlined.Archive) { vm.dialog = Dialog.Compress(items) })
        if (one != null) add(FileAction(if (one.path in fav.favorites) R.string.unfavorite else R.string.favorite, Icons.Outlined.StarOutline) { vm.prefs.toggleFavorite(one.path); vm.clearSelection() })
        add(FileAction(R.string.move_to_vault, Icons.Outlined.Lock) { vm.toVault(items) })
        if (items.size > 1) add(FileAction(R.string.ft_batch_rename, Icons.Outlined.Edit) { vm.open(Screen.BatchRename(items)) })
        if (one != null && !one.isDir) add(FileAction(R.string.ft_checksum_title, Icons.Outlined.Info) { vm.dialog = Dialog.Checksum(one.file) })
        add(FileAction(R.string.details, Icons.Outlined.Info) { vm.dialog = Dialog.Details(items) })
        if (!inSheet && fav.trashDays > 0) add(FileAction(R.string.delete_forever, Icons.Outlined.DeleteForever) { vm.deleteForever(items) })
    }
}

/** Telefonda alttan açılan sayfa, TV'de ortada pencere. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetBox(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (LocalTv.current) androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.width(430.dp).padding(vertical = 16.dp), shape = RoundedCornerShape(22.dp), color = ak.card, contentColor = ak.text) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 18.dp), content = content) }
    } else ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = ak.card, contentColor = ak.text, sheetMaxWidth = 560.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), content = content)
    }
}

@Composable
fun BigAction(a: FileAction, modifier: Modifier, onDone: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).tvRing(shape).clickable(role = Role.Button) { onDone(); a.run() }
            .heightIn(min = 74.dp).padding(horizontal = 2.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(15.dp)).background(ak.blue.copy(alpha = if (ak.dark) .19f else .10f)), contentAlignment = Alignment.Center) {
            Icon(a.icon, null, Modifier.size(23.dp), tint = ak.blueText)
        }
        Text(stringResource(a.label), color = ak.text, fontSize = capped(12), lineHeight = capped(15), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ActionRow(icon: ImageVector, label: String, note: String? = null, tint: Color? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).tvRing(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(24.dp), tint = tint ?: ak.dim)
    Text(label, Modifier.weight(1f).padding(start = 18.dp), color = tint ?: ak.text, fontSize = 16.sp)
    if (note != null) Text(note, Modifier.padding(start = 10.dp), color = ak.dim, fontSize = 14.sp)
}

@Composable
fun FileMenuSheet(vm: Vm, f: FileItem, onClose: () -> Unit) {
    val c = LocalContext.current
    val tv = LocalTv.current
    val fail = stringResource(R.string.no_app)
    val s by vm.prefs.state.collectAsState()
    val top = listOf(
        FileAction(R.string.copy, Icons.Outlined.ContentCopy) { vm.toClipboard(listOf(f), false) },
        FileAction(R.string.move, Icons.AutoMirrored.Outlined.DriveFileMove) { vm.toClipboard(listOf(f), true) },
        if (f.isDir || tv) FileAction(R.string.compress_short, Icons.Outlined.Archive) { vm.dialog = Dialog.Compress(listOf(f)) }
        else FileAction(R.string.share, Icons.Outlined.Share) { if (!share(c, listOf(f))) vm.ops.say(fail) },
        FileAction(R.string.rename_short, Icons.Outlined.Edit) { vm.dialog = Dialog.Rename(f) },
    )
    val rest = moreActions(vm, listOf(f), true).filter { !(tv && it.label == R.string.compress) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (tv) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } } }
    SheetBox(onClose) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FileIcon(f.name, f.isDir, f.path, 50.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(f.name, color = ak.text, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(meta(f), f.file.parentFile?.name.orEmpty()).filter { it.isNotEmpty() }.joinToString(" • "), Modifier.padding(top = 3.dp), color = ak.dim, fontSize = 14.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { top.forEachIndexed { i, a -> BigAction(a, Modifier.weight(1f).then(if (i == 0) Modifier.focusRequester(first) else Modifier), onClose) } }
        if (!f.isDir && Archives.canOpen(f.name)) MainBtn(stringResource(if (extOf(f.name) == "zip") R.string.open_zip else R.string.open_archive), { onClose(); vm.open(Screen.Arc(f.path)) }, Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 54.dp))
        Column(Modifier.padding(top = 8.dp)) { rest.forEach { a -> ActionRow(a.icon, stringResource(a.label)) { onClose(); a.run() } } }
        HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 8.dp), color = ak.line)
        val danger = if (ak.dark) Color(0xFFFF7F76) else Color(0xFFC62F25)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(danger.copy(alpha = if (ak.dark) .09f else .06f)).padding(4.dp)) {
            Text(stringResource(R.string.fui2_delete_actions), color = danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, top = 6.dp))
            ActionRow(Icons.Outlined.Delete, stringResource(R.string.delete), stringResource(if (s.trashDays == 0) R.string.is_permanent else if (s.askDelete) R.string.delete_asks_each_time else R.string.goes_to_trash), danger) { onClose(); vm.delete(listOf(f)) }
            if (s.trashDays > 0) ActionRow(Icons.Outlined.DeleteForever, stringResource(R.string.delete_forever), stringResource(R.string.skips_trash), danger) { onClose(); vm.deleteForever(listOf(f)) }
        }
    }
}
