package com.armageddon.yonetici.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.height
import com.armageddon.yonetici.ops.OpState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.foundation.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.AppInfo
import com.armageddon.yonetici.data.Apps
import com.armageddon.yonetici.data.foldText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun launchApp(c: Context, pkg: String): Boolean =
    c.packageManager.getLaunchIntentForPackage(pkg)?.let { runCatching { c.startActivity(it) }.isSuccess } ?: false

private fun appSettings(c: Context, pkg: String): Boolean =
    runCatching { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }.isSuccess

private fun uninstallApp(c: Context, pkg: String): Boolean =
    runCatching { c.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))) }.isSuccess

private fun clearCaches(c: Context): Boolean =
    Build.VERSION.SDK_INT >= 30 && runCatching { c.startActivity(Intent(StorageManager.ACTION_CLEAR_APP_CACHE)) }.isSuccess

private fun usageSettings(c: Context): Boolean =
    runCatching { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }.isSuccess ||
        runCatching { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${c.packageName}"))) }.isSuccess

@Composable
fun AppIcon(pkg: String, size: Dp) {
    val c = LocalContext.current
    val img by produceState<ImageBitmap?>(null, pkg) { value = withContext(Dispatchers.IO) { Apps.icon(c, pkg) } }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * .24f)).background(ak.cardHi), contentAlignment = Alignment.Center) {
        val b = img
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Icon(Icons.Rounded.Android, null, Modifier.size(size * .56f), tint = ak.dim)
    }
}

@Composable
fun AppsScreen(vm: Vm) {
    val c = LocalContext.current
    val tv = LocalTv.current
    val version by vm.ops.version.collectAsState()
    val operation by vm.ops.state.collectAsState()
    val backupRunning = operation?.title == R.string.op_backup
    var usage by remember { mutableStateOf(Apps.hasUsageAccess(c)) }
    LaunchedEffect(version) { usage = Apps.hasUsageAccess(c) }
    val apps by produceState<List<AppInfo>?>(null, version) { value = withContext(Dispatchers.IO) { Apps.list(c) } }
    var filter by rememberSaveable { mutableStateOf(0) }
    var sort by rememberSaveable { mutableStateOf(0) }
    var q by rememberSaveable { mutableStateOf("") }
    var sheet by remember { mutableStateOf<AppInfo?>(null) }
    val sizes = remember { mutableStateMapOf<String, Long>() }
    val fail = stringResource(R.string.no_setting_screen)

    val shown = remember(apps, filter, sort, q) {
        val base = apps.orEmpty().filter { when (filter) { 1 -> it.system; 2 -> true; else -> !it.system } }
        val k = foldText(q.trim())
        val f = if (k.isEmpty()) base else base.filter { foldText(it.label).contains(k) || it.pkg.contains(k, true) }
        when (sort) { 1 -> f.sortedByDescending { it.apkSize }; 2 -> f.sortedByDescending { it.updated }; else -> f }
    }
    sheet?.let { app -> AppSheet(vm, app, usage, backupRunning) { sheet = null } }
    val first = remember { FocusRequester() }
    val target = shown.firstOrNull()?.pkg
    LaunchedEffect(tv, target, vm.pickingApps) { if (tv && target != null && vm.pickedApps.isEmpty()) { repeat(10) { kotlinx.coroutines.delay(50); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } } }

    Column(Modifier.fillMaxSize().imePadding()) {
        if (vm.pickingApps) TopBar(stringResource(R.string.n_selected, vm.pickedApps.size), { vm.back() }) {
            Ic(Icons.Rounded.SelectAll, stringResource(R.string.select_all), { if (shown.all { it.pkg in vm.pickedApps }) vm.pickedApps.clear() else shown.forEach { vm.pickedApps[it.pkg] = it } })
        } else TopBar(stringResource(R.string.apps), { vm.back() }) {
            Box {
                var menu by remember { mutableStateOf(false) }
                Ic(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort), { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    listOf(R.string.sort_az to 0, R.string.sort_largest to 1, R.string.sort_newest to 2).forEach { (l, v) ->
                        DropdownMenuItem({ Text(stringResource(l), fontSize = 16.sp) }, { menu = false; sort = v })
                    }
                }
            }
        }
        if (!tv) Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
            val fm = LocalFocusManager.current
            Row(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(ak.card).heightIn(min = 50.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(22.dp), tint = ak.blueText)
                Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (q.isEmpty()) Text(stringResource(R.string.search_apps), color = ak.dim, fontSize = 16.sp, maxLines = 1)
                    BasicTextField(q, { q = it }, Modifier.fillMaxWidth().tvEdit(), textStyle = TextStyle(ak.text, 16.sp), cursorBrush = SolidColor(ak.blueText), singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { fm.clearFocus() }))
                }
                if (q.isNotEmpty()) Ic(Icons.Rounded.Close, stringResource(R.string.clear), { q = "" })
            }
        }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.apps_installed, R.string.apps_system_f, R.string.apps_all).forEachIndexed { i, l -> AppChip(stringResource(l), filter == i) { filter = i } }
        }
        Box(Modifier.weight(1f)) {
            when {
                apps == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> LazyColumn(Modifier.fillMaxSize(), vm.listStates.getOrPut("apps") { LazyListState() }, PaddingValues(bottom = if (tv) 30.dp else 90.dp)) {
                    if (!usage && !vm.pickingApps && Build.VERSION.SDK_INT >= 26) item(key = "usage") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), { if (!usageSettings(c)) vm.ops.say(fail) }) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Info, null, tint = ak.blueText)
                                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                                    Text(stringResource(R.string.usage_access), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                    Text(stringResource(R.string.usage_access_sub), Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 18.sp)
                                }
                                Text("›", color = ak.dim, fontSize = 22.sp)
                            }
                        }
                    }
                    if (!vm.pickingApps && shown.isNotEmpty()) item(key = "backup") {
                        if (backupRunning) Text(stringResource(R.string.fui2_backup_running), color = ak.blueText, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp))
                        else Wide(Icons.Outlined.Archive, stringResource(R.string.backup_many)) { vm.pickingApps = true }
                    }
                    if (!vm.pickingApps && Build.VERSION.SDK_INT >= 30) item(key = "clear") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).tvRing(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { if (!clearCaches(c)) vm.ops.say(fail) }.heightIn(min = 54.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CleaningServices, null, Modifier.size(23.dp), tint = ak.blueText)
                            Text(stringResource(R.string.clear_caches), Modifier.padding(start = 16.dp), color = ak.blueText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (shown.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_apps), color = ak.dim, fontSize = 16.sp) } }
                    items(shown, key = { it.pkg }) { app ->
                        AppRow(app, usage, sizes, if (app.pkg == target) Modifier.focusRequester(first) else Modifier, if (vm.pickingApps) app.pkg in vm.pickedApps else null, { if (!backupRunning) { vm.pickingApps = true; vm.pickedApps[app.pkg] = app } }) { if (!vm.pickingApps) sheet = app else if (vm.pickedApps.remove(app.pkg) == null) vm.pickedApps[app.pkg] = app }
                    }
                }
            }
        }
        if (vm.pickingApps && !backupRunning) ActionBar(size(vm.pickedApps.values.sumOf { it.apkSize }), stringResource(R.string.backup_go), { vm.back() }) { if (vm.pickedApps.isNotEmpty()) vm.backup(vm.pickedApps.values.sortedBy { it.label }) }
    }
}

@Composable
fun AppChip(text: String, on: Boolean, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(RoundedCornerShape(22.dp)).background(if (on) ak.blue.copy(alpha = .28f) else ak.card).tvRing(RoundedCornerShape(22.dp)).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 18.dp, vertical = 9.dp),
    color = if (on) ak.text else ak.dim, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
)

@Composable
private fun Wide(icon: ImageVector, text: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).tvRing(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(23.dp), tint = ak.blueText)
    Text(text, Modifier.padding(start = 16.dp), color = ak.blueText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun AppRow(app: AppInfo, usage: Boolean, sizes: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Long>, modifier: Modifier, picked: Boolean?, onLong: () -> Unit, onClick: () -> Unit) {
    val c = LocalContext.current
    if (usage && Build.VERSION.SDK_INT >= 26) LaunchedEffect(app.pkg) { if (app.pkg !in sizes) withContext(Dispatchers.IO) { Apps.installedSize(c, app.pkg) }.let { if (it >= 0) sizes[app.pkg] = it } }
    val shown = sizes[app.pkg] ?: app.apkSize
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (picked == true) ak.cardHi else Color.Transparent).combinedClickable(role = Role.Button, onLongClick = onLong, onClick = onClick).heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(app.pkg, 46.dp)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(app.label, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(size(shown), app.version.takeIf { it.isNotBlank() }?.let { stringResource(R.string.app_version, it) }).filterNotNull().joinToString(" • "), Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (picked != null) SelectDot(picked)
    }
}

@Composable
private fun AppSheet(vm: Vm, app: AppInfo, usage: Boolean, backupRunning: Boolean, onClose: () -> Unit) {
    val c = LocalContext.current
    val fail = stringResource(R.string.no_setting_screen)
    val noApp = stringResource(R.string.no_app)
    var details by remember(app.pkg) { mutableStateOf(false) }
    if (details) {
        PackageDetails(app.pkg) { details = false }
        return
    }
    val usedText = if (usage && Build.VERSION.SDK_INT >= 26) {
        val s by produceState(-1L, app.pkg) { value = withContext(Dispatchers.IO) { Apps.installedSize(c, app.pkg) } }
        if (s >= 0) size(s) else null
    } else null
    SheetBox(onClose) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, 52.dp)
            Column(Modifier.padding(start = 14.dp)) {
                Text(app.label, color = ak.text, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(usedText, app.version.takeIf { it.isNotBlank() }, if (app.system) stringResource(R.string.apps_sub_system) else null).joinToString(" • "), Modifier.padding(top = 3.dp), color = ak.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (app.launchable) AppAction(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.app_open)) { onClose(); if (!launchApp(c, app.pkg)) vm.ops.say(noApp) }
        AppAction(Icons.Outlined.Info, stringResource(R.string.details), app.pkg) { details = true }
        AppAction(Icons.Outlined.Info, stringResource(R.string.app_info), stringResource(R.string.app_info_sub)) { onClose(); if (!appSettings(c, app.pkg)) vm.ops.say(fail) }
        if (!backupRunning) AppAction(Icons.Outlined.Archive, stringResource(R.string.backup_one), if (app.splits.isEmpty()) null else stringResource(R.string.backup_split)) { onClose(); vm.backup(listOf(app)) }
        AppAction(Icons.Outlined.Share, stringResource(R.string.apk_share)) { onClose(); vm.shareApk(app) }
        AppAction(Icons.Outlined.Delete, stringResource(R.string.app_uninstall), tint = Danger) { onClose(); if (!uninstallApp(c, app.pkg)) vm.ops.say(fail) }
    }
}

@Composable
private fun AppAction(icon: ImageVector, label: String, sub: String? = null, tint: Color? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).tvRing(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(24.dp), tint = tint ?: ak.dim)
    Column(Modifier.padding(start = 18.dp)) {
        Text(label, color = tint ?: ak.text, fontSize = 16.sp)
        if (sub != null) Text(sub, Modifier.padding(top = 1.dp), color = ak.dim, fontSize = 13.sp, lineHeight = 17.sp)
    }
}

/** One source of truth: actual Ops progress. No fake percent or promise of immediate cancellation. */
@Composable
fun BackupProgressCard(operation: OpState, onCancel: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(ak.blue.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Archive, null, Modifier.size(23.dp), tint = ak.blueText)
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(stringResource(R.string.op_backup), color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (operation.cancelRequested) stringResource(R.string.fui2_backup_cancelling)
                         else operation.name.ifBlank { stringResource(R.string.fui2_backup_preparing) },
                        color = ak.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                }
                if (operation.total > 0) Text(percent(operation.fraction), color = ak.blueText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            if (operation.total > 0) LinearProgressIndicator({ operation.fraction }, Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(8.dp)), color = ak.blue, trackColor = ak.line)
            else LinearProgressIndicator(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(8.dp)), color = ak.blue, trackColor = ak.line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (operation.total > 0) stringResource(R.string.fui2_backup_bytes, size(operation.done.coerceAtMost(operation.total)), size(operation.total))
                    else stringResource(R.string.fui2_backup_preparing), color = ak.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onCancel, enabled = !operation.cancelRequested, modifier = Modifier.tvRing(RoundedCornerShape(10.dp))) {
                    Text(stringResource(if (operation.cancelRequested) R.string.fui2_backup_cancelling else R.string.cancel), color = if (operation.cancelRequested) ak.dim else Danger, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
