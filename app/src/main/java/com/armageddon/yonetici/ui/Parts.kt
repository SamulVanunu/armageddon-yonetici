package com.armageddon.yonetici.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.data.extOf
import com.armageddon.yonetici.data.formatSize
import com.armageddon.yonetici.data.kindOf
import java.time.Instant
import kotlin.math.roundToInt
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val s = RoundedCornerShape(16.dp)
    val a = ak
    if (onClick != null) Surface(onClick, modifier.tvRing(s), shape = s, color = a.card, contentColor = a.text, border = BorderStroke(1.dp, a.line)) { Column(content = content) }
    else Surface(modifier, shape = s, color = a.card, contentColor = a.text, border = BorderStroke(1.dp, a.line)) { Column(content = content) }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val tv = LocalTv.current
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(top = if (tv) 22.dp else 0.dp).heightIn(min = 60.dp).padding(start = 6.dp, end = if (tv) 30.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        // TV'de geri tuşu kumandadadır.
        if (onBack != null && !tv) Ic(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), onBack) else Spacer(Modifier.width(14.dp))
        Text(title, Modifier.weight(1f).padding(start = 6.dp).semantics { heading() }, color = ak.text, fontSize = if (tv) 25.sp else 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun Ic(icon: ImageVector, label: String?, onClick: () -> Unit, tint: Color = ak.text, enabled: Boolean = true) =
    IconButton(onClick, Modifier.size(48.dp).tvRing(CircleShape), enabled = enabled) { Icon(icon, label, tint = if (enabled) tint else ak.dim.copy(alpha = .5f)) }

/** Yenileme düğmesi: sayım sürerken döner. */
@Composable
fun RefreshBtn(busy: Boolean, onClick: () -> Unit) {
    val turn = if (busy) androidx.compose.animation.core.rememberInfiniteTransition(label = "yenile").animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "yenile").value else 0f
    IconButton(onClick, Modifier.size(48.dp).tvRing(CircleShape), enabled = !busy) { Icon(androidx.compose.material.icons.Icons.Rounded.Refresh, stringResource(R.string.refresh), Modifier.graphicsLayer { rotationZ = turn }, tint = if (busy) ak.blueText else ak.text) }
}

/** Telefonda aşağı çekince yeniler. TV'de çekme yoktur, düğme kullanılır. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun Pull(busy: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    if (LocalTv.current) return content()
    val st = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(busy, onRefresh, Modifier.fillMaxSize(), st, indicator = {
        androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(st, busy, Modifier.align(Alignment.TopCenter).statusBarsPadding(), containerColor = ak.cardHi, color = ak.blueText)
    }) { content() }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (action != null) Text("$action  →", Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 12.dp, vertical = 13.dp), color = ak.blueText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        else Spacer(Modifier.height(46.dp))
    }
}

@Composable
fun Bar(fraction: Float, modifier: Modifier = Modifier, h: Dp = 9.dp) {
    val a = ak
    Canvas(modifier.height(h)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(a.track, cornerRadius = r)
        if (fraction > 0) drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF3B9BFF), Color(0xFF0A6BFF))), size = Size((size.width * fraction.coerceIn(0f, 1f)).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

@Composable
fun percent(f: Float): String = stringResource(R.string.percent, (f * 100).let { if (it > 99f && it < 100f) 99 else it.roundToInt() })

@Composable
fun FolderIcon(size: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) {
    val w = this.size.width; val h = this.size.height
    val r = CornerRadius(w * .08f)
    val back = Path().apply {
        addRoundRect(RoundRect(0f, h * .12f, w * .46f, h * .5f, r)); addRoundRect(RoundRect(0f, h * .22f, w, h * .6f, r))
    }
    drawPath(back, Color(0xFF0B55D9))
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF4AA5FF), Color(0xFF1268F5)), Offset(0f, h * .28f), Offset(w, h * .9f)), Offset(0f, h * .28f), Size(w, h * .6f), r)
}

/** Kartlardaki mavi hafıza kartı. */
@Composable
fun CardIcon(w: Dp) = Canvas(Modifier.size(w, w * 1.32f)) {
    val x = size.width; val y = size.height
    val p = Path().apply { moveTo(x * .24f, 0f); lineTo(x * .92f, 0f); quadraticTo(x, 0f, x, y * .06f); lineTo(x, y * .94f); quadraticTo(x, y, x * .92f, y); lineTo(x * .08f, y); quadraticTo(0f, y, 0f, y * .94f); lineTo(0f, y * .17f); close() }
    drawPath(p, Brush.verticalGradient(listOf(Color(0xFF3F9CFF), Color(0xFF0B5CF5))))
    for (i in 0..3) drawRoundRect(Color(0xFF062A6E), Offset(x * (.27f + i * .16f), y * .09f), Size(x * .08f, y * .16f), CornerRadius(x * .03f))
    logoA(x * .28f, y * .42f, x * .44f)
}

private fun docColor(ext: String) = when (ext) {
    "pdf" -> Color(0xFFF03E2F)
    "doc", "docx", "odt", "rtf" -> Color(0xFF2F7BF0)
    "xls", "xlsx", "ods", "csv" -> Color(0xFF1C9A5B)
    "ppt", "pptx", "odp" -> Color(0xFFE8742C)
    else -> Color(0xFF6B7890)
}

@Composable
private fun DocIcon(ext: String, size: Dp) {
    val c = docColor(ext)
    Box(Modifier.size(size * .78f, size * .94f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width; val h = this.size.height; val r = w * .12f; val f = w * .32f
            drawPath(Path().apply { moveTo(r, 0f); lineTo(w - f, 0f); lineTo(w, f); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(r, h); quadraticTo(0f, h, 0f, h - r); lineTo(0f, r); quadraticTo(0f, 0f, r, 0f); close() }, c)
            drawPath(Path().apply { moveTo(w - f, 0f); lineTo(w - f, f); lineTo(w, f); close() }, Color.White.copy(alpha = .45f))
        }
        val t = ext.uppercase().take(4)
        val fs = with(androidx.compose.ui.platform.LocalDensity.current) { (size * if (t.length > 3) .19f else .24f).toSp() }
        if (t.isNotEmpty()) Text(t, Modifier.padding(top = size * .16f), color = Color.White, fontSize = fs, lineHeight = fs, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun TileIcon(icon: ImageVector, tint: Color, size: Dp) = Box(
    Modifier.size(size).clip(RoundedCornerShape(size * .18f)).background(ak.cardHi).border(1.dp, ak.line, RoundedCornerShape(size * .18f)), contentAlignment = Alignment.Center,
) { Icon(icon, null, Modifier.size(size * .58f), tint = tint) }

@Composable
fun FileIcon(name: String, isDir: Boolean, path: String?, size: Dp = 48.dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when (if (isDir) Kind.FOLDER else kindOf(name)) {
            Kind.FOLDER -> FolderIcon(size)
            Kind.IMAGE, Kind.VIDEO -> {
                val video = kindOf(name) == Kind.VIDEO
                val shape = RoundedCornerShape(size * .18f)
                Box(Modifier.fillMaxSize().clip(shape).background(ak.cardHi).border(1.dp, ak.line, shape), contentAlignment = Alignment.Center) {
                    if (!video) Icon(Icons.Rounded.Image, null, Modifier.size(size * .52f), tint = Color(0xFF6B76FF))
                    if (!path.isNullOrEmpty()) AsyncImage(ImageRequest.Builder(LocalContext.current).data(java.io.File(path)).size(256).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (video) Box(Modifier.size(size * .5f).clip(CircleShape).background(Color(0x99060A14)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(size * .38f), tint = Color(0xFF9BB4FF)) }
                }
            }
            Kind.AUDIO -> TileIcon(Icons.Rounded.MusicNote, Color(0xFF17A9E6), size)
            Kind.ZIP -> TileIcon(Icons.Rounded.FolderZip, Color(0xFF3C83FF), size)
            Kind.APK -> TileIcon(Icons.Rounded.Android, Color(0xFF35B871), size)
            else -> if (com.armageddon.yonetici.data.hiddenByXiaomi(name)) TileIcon(androidx.compose.material.icons.Icons.Rounded.Lock, Color(0xFFF0A13C), size) else DocIcon(extOf(name), size)
        }
    }
}

@Composable
fun shortDate(ms: Long): String {
    if (ms <= 0) return ""
    val loc = LocalConfiguration.current.locales[0]
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return t.format(DateTimeFormatter.ofPattern(if (t.toLocalDate() == LocalDate.now()) "HH:mm" else "dd.MM.yyyy", loc))
}

@Composable
fun size(bytes: Long) = formatSize(bytes, LocalConfiguration.current.locales[0])

@Composable
fun meta(i: FileItem): String {
    val a = if (i.isDir) (if (i.childCount >= 0) pluralStringResource(R.plurals.items, i.childCount, i.childCount) else "") else size(i.size)
    return listOf(a, shortDate(i.modified)).filter { it.isNotEmpty() }.joinToString(" • ")
}

@Composable
fun SelectDot(on: Boolean, modifier: Modifier = Modifier) = Box(
    modifier.size(24.dp).clip(CircleShape).then(if (on) Modifier.background(ak.blue) else Modifier.border(2.dp, ak.dim, CircleShape)), contentAlignment = Alignment.Center,
) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = Color.White) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(i: FileItem, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit, onMore: (() -> Unit)?, sub: String = meta(i), look: String = i.name) {
    val state = stringResource(if (selected) R.string.selected else R.string.not_selected)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 1.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) ak.cardHi else Color.Transparent)
            .combinedClickable(onLongClick = onLong, onClick = onClick).then(if (selecting) Modifier.semantics { stateDescription = state } else Modifier)
            .heightIn(min = 68.dp).padding(start = 14.dp, end = if (selecting || onMore == null) 16.dp else 0.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileIcon(look, i.isDir, i.path, 46.dp)
        Column(Modifier.weight(1f).padding(start = 18.dp, end = 8.dp)) {
            Text(i.name, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(sub, Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selecting) SelectDot(selected) else if (onMore != null) Ic(Icons.Rounded.MoreVert, stringResource(R.string.more_for, i.name), onMore, ak.dim)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileCell(i: FileItem, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val state = stringResource(if (selected) R.string.selected else R.string.not_selected)
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).background(if (selected) ak.cardHi else Color.Transparent).combinedClickable(onLongClick = onLong, onClick = onClick)
            .then(if (selecting) Modifier.semantics { stateDescription = state } else Modifier).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.15f), contentAlignment = Alignment.Center) {
            FileIcon(i.name, i.isDir, i.path, 78.dp)
            if (selecting) SelectDot(selected, Modifier.align(Alignment.TopEnd))
        }
        Text(i.name, color = ak.text, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(if (i.isDir) meta(i).substringBefore(" •") else size(i.size), color = ak.dim, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, text: String? = null, action: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxSize().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
) {
    Icon(icon, null, Modifier.size(56.dp), tint = ak.dim)
    Text(title, Modifier.padding(top = 16.dp), color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    if (text != null) Text(text, Modifier.padding(top = 6.dp, bottom = 16.dp), color = ak.dim, fontSize = 15.sp, textAlign = TextAlign.Center)
    action()
}

@Composable
fun SettingRow(icon: ImageVector, title: String, value: String? = null, sub: String? = null, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = ak.blueText)
        Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            Text(title, color = ak.text, fontSize = 16.sp)
            if (sub != null) Text(sub, color = ak.dim, fontSize = 13.sp, lineHeight = 17.sp)
        }
        if (value != null) Text(value, color = ak.dim, fontSize = 15.sp)
        if (trailing != null) trailing() else Text("›", Modifier.padding(start = 12.dp), color = ak.dim, fontSize = 22.sp)
    }
}

/** Dar alanlardaki kısa etiketler çok büyük yazı ayarında kesilmesin diye büyümeyi sınırlar. */
@Composable
fun capped(size: Int, max: Float = 1.15f): androidx.compose.ui.unit.TextUnit {
    val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
    return (size * minOf(fs, max) / fs).sp
}
