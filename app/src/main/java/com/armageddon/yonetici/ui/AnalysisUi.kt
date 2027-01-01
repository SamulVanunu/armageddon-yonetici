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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Category
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Finder
import com.armageddon.yonetici.data.Trash
import com.armageddon.yonetici.data.TrashEntry
import com.armageddon.yonetici.data.TrashStats
import com.armageddon.yonetici.data.TrashStatsReader
import com.armageddon.yonetici.data.Usage
import com.armageddon.yonetici.data.Volume
import com.armageddon.yonetici.data.VolumeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun AnalysisScreen(vm: Vm) {
    var cleaning by remember { mutableStateOf(false) }
    if (cleaning) { CleanerScreen(vm) { cleaning = false }; return }
    val version by vm.ops.version.collectAsState()
    val vol = vm.volumes.firstOrNull { it.type == VolumeType.INTERNAL }
    LaunchedEffect(Unit) { vm.watchVolumes() }
    // Açılınca eski sonuç hemen görünür; o sayımdan sonra dosyalar değiştiyse yeniden sayılır.
    LaunchedEffect(version, vol?.root, vm.measuring) { if (vol != null && !vm.measuring && vm.usageOld) vm.refreshStorage() }
    val large by produceState(emptyList<FileItem>(), version) { value = withContext(Dispatchers.IO) { vm.app.media.query(Category.LARGE, 5) } }
    val trash by produceState(0L, version, vm.volumes) { value = withContext(Dispatchers.IO) { Trash.list(vm.roots).sumOf { it.size } } }
    val menu = LocalFileMenu.current
    if (vol != null) Pull(vm.measuring, { vm.refreshStorage() }) { AnalysisContent(vol, vm.usage, remember(vol) { vm.prefs.usageHistory() }, large, trash, { vm.open(it) }, { menu.open(it, large) }, { menu.more(it) }, if (vm.screen == Screen.Analysis) ({ vm.back() }) else null, vm.usageAt, vm.measuring, onClean = { cleaning = true }) { vm.refreshStorage() } }
}

@Composable
fun AnalysisContent(vol: Volume, u: Usage?, history: List<Pair<LocalDate, Long>>, large: List<FileItem>, trash: Long, onScreen: (Screen) -> Unit, onFile: (FileItem) -> Unit, onMore: (FileItem) -> Unit, onBack: (() -> Unit)? = null, at: Long = 0, busy: Boolean = false, onClean: (() -> Unit)? = null, onRefresh: () -> Unit = {}) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            TopBar(stringResource(R.string.storage_analysis), onBack) { RefreshBtn(busy, onRefresh) }
            if (onClean != null) androidx.compose.material3.OutlinedButton(onClick = onClean, modifier = Modifier.padding(horizontal = 18.dp).fillMaxWidth().tvRing()) { Text(stringResource(R.string.clean_title)) }
            val t = if (at > 0) java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()) else null
            Text(if (busy) stringResource(R.string.counting) else if (t != null) stringResource(R.string.updated_at, t.format(java.time.format.DateTimeFormatter.ofPattern(if (t.toLocalDate() == LocalDate.now()) "HH:mm" else "d MMMM HH:mm", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]))) else "", Modifier.padding(start = 20.dp, bottom = 6.dp), color = ak.dim, fontSize = 14.sp)
        }
        item {
            // Uygulama ve sistem alanı: toplam kullanımdan dosyalar çıkınca kalan.
            val rest = if (u == null) 0 else (vol.used - u.sum - trash).coerceAtLeast(0)
            val parts = if (u == null) emptyList() else listOf(
                Triple(R.string.apps_system, rest, Color(0xFF1F80FF)), Triple(R.string.images, u.images, Color(0xFFFF9A4A)), Triple(R.string.videos, u.videos, Color(0xFFFF5C35)),
                Triple(R.string.music, u.audio, Color(0xFF6C5BFF)), Triple(R.string.documents, u.docs, Color(0xFF1FB6D9)), Triple(R.string.other, u.other + trash, Color(0xFF8A84A8)),
            )
            Row(Modifier.fillMaxWidth().tvStop().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                    Donut(parts.map { (it.second.toFloat() / vol.total) to it.third }, Modifier.fillMaxSize())
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(percent(vol.fraction), color = ak.text, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.used), color = ak.dim, fontSize = 14.sp)
                    }
                }
                Column(Modifier.weight(1f).padding(start = 20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (u == null) Text(stringResource(R.string.calculating), color = ak.dim, fontSize = 15.sp)
                    parts.forEach { (l, v, c) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                            Text(stringResource(l), Modifier.weight(1f).padding(start = 10.dp, end = 6.dp), color = ak.text, fontSize = 14.sp, lineHeight = 17.sp)
                            Text(size(v), color = ak.text, fontSize = 14.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        item {
            Column(Modifier.tvStop().padding(start = 18.dp, end = 18.dp, top = 18.dp)) {
                Row(Modifier.height(112.dp)) {
                    Column(Modifier.width(66.dp).fillMaxSize().weight(1f, false), verticalArrangement = Arrangement.SpaceBetween) {
                        listOf(vol.total, vol.total / 2, 0L).forEach { Text(size(it), color = ak.dim, fontSize = 13.sp, lineHeight = 14.sp, maxLines = 1) }
                    }
                    val today = LocalDate.now()
                    AreaChart(history.map { 1f - ChronoUnit.DAYS.between(it.first, today) / 6f }, history.map { it.second.toFloat() / vol.total }, Modifier.weight(4f).fillMaxSize().padding(vertical = 6.dp))
                }
                Text(stringResource(R.string.last_7_days), Modifier.fillMaxWidth().padding(start = 66.dp, top = 4.dp), color = ak.text, fontSize = 14.sp, textAlign = TextAlign.Center)
                if (history.size < 2) Text(stringResource(R.string.chart_note), Modifier.fillMaxWidth().padding(top = 4.dp), color = ak.dim, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
        }
        item { Spacer(Modifier.height(12.dp)); SectionTitle(stringResource(R.string.largest_files), if (large.isEmpty()) null else stringResource(R.string.all), { onScreen(Screen.Files(Category.LARGE)) }) }
        if (large.isEmpty()) item { Text(stringResource(R.string.no_large), Modifier.padding(horizontal = 20.dp), color = ak.dim, fontSize = 15.sp) }
        items(large, key = { it.path }) { f -> FileRow(f, false, false, { onFile(f) }, { onMore(f) }, { onMore(f) }) }
        item { Spacer(Modifier.height(8.dp)); SectionTitle(stringResource(R.string.clean_up)) }
        item {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                SettingRow(Icons.Outlined.ContentCopy, stringResource(R.string.duplicates), onClick = { onScreen(Screen.Duplicates) })
                SettingRow(Icons.Outlined.Delete, stringResource(R.string.trash), size(trash), onClick = { onScreen(Screen.TrashBin) })
            }
        }
    }
}

@Composable
fun DuplicatesScreen(vm: Vm) {
    var groups by remember { mutableStateOf<List<List<FileItem>>?>(null) }
    var prog by remember { mutableFloatStateOf(0f) }
    val pick = remember { mutableStateMapOf<String, FileItem>() }
    LaunchedEffect(Unit) {
        val r = withContext(Dispatchers.IO) { val s = this; Finder.duplicates(vm.app.media.all(50_000), { s.isActive }) { prog = it } }
        // Her grupta en eski dosya kalır, sonradan oluşan kopyalar işaretlenir.
        r.forEach { g -> g.drop(1).forEach { pick[it.path] = it } }
        groups = r
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.duplicates), { vm.back() })
        val g = groups
        when {
            g == null -> Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                LinearProgressIndicator({ prog }, Modifier.fillMaxWidth()); Text(stringResource(R.string.comparing), Modifier.padding(top = 16.dp), color = ak.dim, fontSize = 15.sp)
            }
            g.isEmpty() -> Empty(Icons.Rounded.CheckCircle, stringResource(R.string.no_duplicates), stringResource(R.string.no_duplicates_sub))
            else -> {
                LazyColumn(Modifier.weight(1f)) {
                    item { Text(stringResource(R.string.duplicates_note), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = ak.dim, fontSize = 14.sp) }
                    g.forEachIndexed { n, files ->
                        item(key = "h$n") { Text("${size(files[0].size)} × ${files.size}", Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp), color = ak.blueText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                        items(files, key = { it.path }) { f ->
                            FileRow(f, true, f.path in pick, {
                                if (pick.remove(f.path) == null) {
                                    // Son kalan kopya da seçilirse dosya tümüyle silinirdi; buna izin verme.
                                    if (files.count { it.path in pick } < files.size - 1) pick[f.path] = f else vm.ops.say(vm.app.loc.getString(R.string.keep_one))
                                }
                            }, {}, null, f.file.parent.orEmpty())
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().background(ak.bar).navigationBarsPadding().padding(12.dp)) {
                    MainBtn(stringResource(R.string.delete_n, pick.size, size(pick.values.sumOf { it.size })), {
                        val del = pick.values.toList()
                        vm.delete(del)
                        if (vm.prefs.value.trashDays != 0 && !vm.prefs.value.askDelete) { groups = g.map { x -> x.filter { it.path !in pick } }.filter { it.size > 1 }; pick.clear() } else vm.back()
                    }, Modifier.fillMaxWidth(), pick.isNotEmpty())
                }
            }
        }
    }
}

@Composable
fun TrashScreen(vm: Vm) {
    val version by vm.ops.version.collectAsState()
    val list by produceState<List<TrashEntry>?>(null, version, vm.volumes) { value = withContext(Dispatchers.IO) { Trash.list(vm.roots) } }
    val s by vm.prefs.state.collectAsState()
    val pick = remember { mutableStateMapOf<String, TrashEntry>() }
    val l = list.orEmpty()
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.trash), { vm.back() }) {
            if (l.isNotEmpty()) TextBtn(stringResource(if (pick.size == l.size) R.string.select_none else R.string.select_all), { if (pick.size == l.size) pick.clear() else l.forEach { pick[it.dir.path] = it } })
        }
        if (list != null && l.isEmpty()) Empty(Icons.Outlined.Delete, stringResource(R.string.trash_empty), if (s.trashDays > 0) stringResource(R.string.trash_note, s.trashDays) else null)
        else {
            LazyColumn(Modifier.weight(1f)) {
                if (s.trashDays > 0) item { Text(stringResource(R.string.trash_note, s.trashDays), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = ak.dim, fontSize = 14.sp) }
                items(l, key = { it.dir.path }) { e ->
                    val f = remember(e) { FileItem(e.content.path, e.content.name, e.content.isDirectory, e.size, e.deletedAt) }
                    FileRow(f, true, e.dir.path in pick, { if (pick.remove(e.dir.path) == null) pick[e.dir.path] = e }, {}, null, "${size(e.size)} • ${shortDate(e.deletedAt)}")
                }
            }
            Row(Modifier.fillMaxWidth().background(ak.bar).navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val sel = pick.values.toList()
                MainBtn(stringResource(R.string.restore), { pick.clear(); vm.restore(sel) }, Modifier.weight(1f), sel.isNotEmpty())
                val text = pluralStringResource(R.plurals.delete_forever_text, sel.size.coerceAtLeast(1), sel.size)
                MainBtn(stringResource(R.string.delete_forever), { vm.dialog = Dialog.Confirm(R.string.delete_forever, text, R.string.delete, true) { pick.clear(); vm.purge(sel) } }, Modifier.weight(1f), sel.isNotEmpty(), true)
            }
        }
    }
}

@Composable
fun TrashCard(vm: Vm, modifier: Modifier = Modifier) {
    val version by vm.ops.version.collectAsState()
    val op by vm.ops.state.collectAsState()
    val roots = vm.roots
    val stats by produceState<TrashStats>(TrashStats.Loading, version, roots, op != null, vm.access, vm.limited) {
        value = TrashStats.Loading
        if (op == null) {
            value = if (!vm.access || vm.limited) TrashStats.Unknown else withContext(Dispatchers.IO) {
                val context = coroutineContext
                TrashStatsReader.read(roots) { context.ensureActive() }
            }
        }
    }
    val current = if (op != null) TrashStats.Loading else stats
    TrashRow(current, modifier, { vm.open(Screen.TrashBin) }) { entries ->
        val count = entries.size
        val text = vm.app.loc.resources.getQuantityString(R.plurals.delete_forever_text, count, count)
        vm.dialog = Dialog.Confirm(R.string.trash_clear, text, R.string.trash_clear_go, true) { vm.purge(entries) }
    }
}

@Composable
fun TrashRow(stats: TrashStats, modifier: Modifier, onOpen: () -> Unit, onClear: (List<TrashEntry>) -> Unit) {
    if (stats is TrashStats.Ready && stats.entries.isEmpty()) return
    Card(modifier.fillMaxWidth(), onOpen) {
        val tv = LocalTv.current
        Row(Modifier.padding(start = 18.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Delete, null, Modifier.size(24.dp), tint = ak.blueText)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(stringResource(R.string.trash), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                val detail = when (stats) {
                    TrashStats.Loading -> stringResource(R.string.trash3_loading)
                    TrashStats.Unknown -> stringResource(R.string.trash3_unknown)
                    is TrashStats.Ready -> stringResource(R.string.trash3_stats, stats.files.toString(), size(stats.bytes))
                }
                Text(detail, color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp)
            }
            if (!tv && stats is TrashStats.Ready) TextBtn(stringResource(R.string.trash_clear_go), { onClear(stats.entries) })
        }
    }
}
