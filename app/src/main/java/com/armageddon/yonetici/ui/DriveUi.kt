package com.armageddon.yonetici.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.DriveFs
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Quota
import com.armageddon.yonetici.data.RemoteItem

/** Seçili bulut dosyalarına yapılabilenler. */
class CloudActions(val copy: (List<RemoteItem>) -> Unit, val move: (List<RemoteItem>) -> Unit, val download: (List<RemoteItem>) -> Unit, val rename: (RemoteItem) -> Unit, val delete: (List<RemoteItem>) -> Unit, val open: (String) -> Unit)

@Composable
fun drivePart(part: String) = stringResource(when (part) { DriveFs.SHARED -> R.string.drive_shared; DriveFs.DRIVES -> R.string.drive_drives; else -> R.string.drive_mine })
/** "/mine/Tatil" yerine "Drive'ım/Tatil". */
@Composable
fun drivePath(path: String): String { val p = path.trim('/'); return drivePart(p.substringBefore('/')) + p.substringAfter('/', "").let { if (it.isEmpty()) "" else "/$it" } }

/** Google alanı 1024'lü sayar; "15 GB" yazdığı yerde burada 16,1 GB çıkmasın. */
fun asGoogle(b: Long): Long { var v = b.toDouble(); var k = 1L; while (v >= 1024) { v /= 1024; k *= 1000 }; return (v * k).toLong() }

/** Hesap, dolu alan ve bölümler. */
@Composable
fun DriveHead(mail: String, q: Quota?, path: String, onPart: (String) -> Unit) = Column(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(mail, Modifier.weight(1f).padding(end = 12.dp), color = ak.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (q != null) Text(if (q.limit > 0) "${size(asGoogle(q.used))} / ${size(asGoogle(q.limit))}" else stringResource(R.string.drive_used, size(asGoogle(q.used))), color = ak.dim, fontSize = 14.sp, maxLines = 1)
        }
        val part = if (q != null && q.limit > 0) (q.used.toFloat() / q.limit).coerceIn(0f, 1f) else 0f
        if (q == null || q.limit > 0) Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(ak.line)) {
            if (part > 0) Box(Modifier.fillMaxWidth(part.coerceAtLeast(.01f)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(if (part > .95f) Danger else ak.blue))
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOfNotNull(DriveFs.MINE, DriveFs.SHARED, DriveFs.DRIVES.takeIf { q?.drives == true || path.startsWith("/$it") }).forEach { p -> AppChip(drivePart(p), path == "/$p" || path.startsWith("/$p/")) { onPart("/$p") } }
    }
}

@Composable
fun CloudSelectionBar(sel: List<RemoteItem>, edit: Boolean, a: CloudActions) = Row(Modifier.fillMaxWidth().background(ak.bar).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 8.dp)) {
    val m = Modifier.weight(1f)
    RowActionItem(Icons.Outlined.ContentCopy, stringResource(R.string.copy), sel.isNotEmpty(), m) { a.copy(sel) }
    if (edit) RowActionItem(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.move), sel.isNotEmpty(), m) { a.move(sel) }
    RowActionItem(Icons.Outlined.Download, stringResource(R.string.download), sel.isNotEmpty(), m) { a.download(sel) }
    if (edit) RowActionItem(Icons.Outlined.Edit, stringResource(R.string.rename_short), sel.size == 1, m) { a.rename(sel[0]) }
    RowActionItem(Icons.Outlined.Delete, stringResource(R.string.delete), sel.isNotEmpty(), m, Danger) { a.delete(sel) }
}

@Composable
fun cloudMeta(r: RemoteItem): String = if (r.link != null) listOf(stringResource(R.string.google_doc), shortDate(r.modified)).filter { it.isNotEmpty() }.joinToString(" • ") else meta(FileItem("", r.name, r.isDir, r.size, r.modified))

/** Tek dosyanın menüsü; telefondaki dosyaların menüsüyle aynı düzende. */
@Composable
fun CloudMenuSheet(r: RemoteItem, edit: Boolean, a: CloudActions, onClose: () -> Unit) {
    val first = remember { FocusRequester() }; val tv = LocalTv.current
    LaunchedEffect(Unit) { if (tv) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } } }
    val top = listOfNotNull(
        FileAction(R.string.copy, Icons.Outlined.ContentCopy) { a.copy(listOf(r)) },
        if (edit) FileAction(R.string.move, Icons.AutoMirrored.Outlined.DriveFileMove) { a.move(listOf(r)) } else null,
        if (r.file) FileAction(R.string.download, Icons.Outlined.Download) { a.download(listOf(r)) } else null,
        if (edit) FileAction(R.string.rename_short, Icons.Outlined.Edit) { a.rename(r) } else null,
    )
    SheetBox(onClose) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            FileIcon(r.name + r.ext, r.isDir, "", 50.dp)
            Column(Modifier.padding(start = 14.dp)) {
                Text(r.name, color = ak.text, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(cloudMeta(r), Modifier.padding(top = 3.dp), color = ak.dim, fontSize = 14.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { top.forEachIndexed { i, x -> BigAction(x, Modifier.weight(1f).then(if (i == 0) Modifier.focusRequester(first) else Modifier), onClose) } }
        if (r.ext.isNotEmpty()) Text(stringResource(R.string.google_doc_as, r.ext), Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 20.sp)
        if (r.link != null) Column(Modifier.padding(top = 8.dp)) { ActionRow(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.open_in_google)) { onClose(); a.open(r.link) } }
        HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 4.dp), color = ak.line)
        ActionRow(Icons.Outlined.Delete, stringResource(R.string.delete), stringResource(R.string.goes_to_drive_trash), if (ak.dark) Color(0xFFFF6F65) else Color(0xFFC62F25)) { onClose(); a.delete(listOf(r)) }
    }
}
