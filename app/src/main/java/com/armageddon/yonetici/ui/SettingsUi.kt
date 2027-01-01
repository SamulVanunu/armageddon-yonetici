package com.armageddon.yonetici.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import com.armageddon.yonetici.BuildConfig
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.ThemeMode
import com.armageddon.yonetici.data.TvMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Group(title: String, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
    Text(title, Modifier.padding(start = 8.dp, bottom = 7.dp), color = ak.blueText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Card(Modifier.fillMaxWidth()) { content() }
}

@Composable
private fun ModernSettingRow(icon: ImageVector, title: String, value: String? = null, sub: String? = null, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 2.dp).tvRing(shape).clickable(onClick = onClick).heightIn(min = 62.dp).padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).background(ak.blueText.copy(alpha = .11f), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(23.dp), tint = ak.blueText)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = ak.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = ak.dim, fontSize = 13.sp, lineHeight = 18.sp)
            if (value != null && trailing == null) Text(value, color = ak.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing() else Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = ak.dim)
    }
}

@Composable
internal fun Toggle(on: Boolean) = Switch(on, null, colors = androidx.compose.material3.SwitchDefaults.colors(uncheckedThumbColor = ak.dim, uncheckedBorderColor = ak.dim, uncheckedTrackColor = ak.card))

@Composable
fun SettingsScreen(vm: Vm) {
    val s by vm.prefs.state.collectAsState()
    val c = LocalContext.current
    var pick by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf(false) }
    var bioOn by remember(vm.vaultOpen) { mutableStateOf(vm.vault.hasBiometric) }
    val themes = listOf(ThemeMode.SYSTEM to stringResource(R.string.system), ThemeMode.LIGHT to stringResource(R.string.light), ThemeMode.DARK to stringResource(R.string.dark))
    val langs = listOf("" to stringResource(R.string.system), "tr" to "Türkçe", "en" to "English")
    val lang = AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2)
    val tvs = listOf(TvMode.AUTO to stringResource(R.string.automatic), TvMode.ON to stringResource(R.string.on), TvMode.OFF to stringResource(R.string.off))
    val views = listOf(false to stringResource(R.string.view_list), true to stringResource(R.string.view_grid))
    val days = listOf(0, 7, 30, 90).map { it to if (it == 0) stringResource(R.string.off) else stringResource(R.string.n_days, it) }

    if (newPin) {
        androidx.compose.ui.window.Dialog({ newPin = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = ak.bg) {
                val done = stringResource(R.string.pin_changed)
                NewPin(stringResource(R.string.new_pin)) { p -> withContext(Dispatchers.Default) { runCatching { vm.vault.changePin(p) } }.onSuccess { vm.ops.say(done) }.onFailure { vm.ops.say(vm.ops.errorText(it)) }; newPin = false }
            }
        }
    }
    val close = { pick = "" }
    var checking by remember { mutableStateOf(false) }; val scope = androidx.compose.runtime.rememberCoroutineScope(); val latest = stringResource(R.string.update_none); val forget = stringResource(R.string.near_forget_text)
    when (pick) {
        "custom" -> HomeEditor(vm, close)
        "theme" -> Choice(stringResource(R.string.theme), themes, s.theme, close) { t -> vm.prefs.update { it.copy(theme = t) } }
        "lang" -> Choice(stringResource(R.string.language), langs, lang, close) { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it)) }
        "tv" -> Choice(stringResource(R.string.tv_view), tvs, s.tv, close) { v -> vm.prefs.update { it.copy(tv = v) }; Bio.activity(c)?.recreate() }
        "view" -> Choice(stringResource(R.string.default_view), views, s.grid, close) { v -> vm.prefs.update { it.copy(grid = v) } }
        "sort" -> SortDialog(vm, close)
        "versions" -> ReleaseHistoryBox(close)
        "trash" -> Choice(stringResource(R.string.trash_keep), days, s.trashDays, close) { d -> vm.prefs.update { it.copy(trashDays = d) } }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            TopBar(stringResource(R.string.tab_settings), null)
            if (BuildConfig.TEST_CHANNEL) Card(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text(stringResource(R.string.test_update_channel), Modifier.padding(start = 16.dp, top = 12.dp), color = ak.blueText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("v" + BuildConfig.VERSION_NAME, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = ak.text, fontSize = 14.sp)
            }
        }
        item {
            Group(stringResource(R.string.appearance)) {
                ModernSettingRow(Icons.AutoMirrored.Outlined.ViewList, stringResource(R.string.custom_home), onClick = { pick = "custom" })
                ModernSettingRow(Icons.Outlined.DarkMode, stringResource(R.string.theme), themes.first { it.first == s.theme }.second, onClick = { pick = "theme" })
                ModernSettingRow(Icons.Outlined.Language, stringResource(R.string.language), langs.firstOrNull { it.first == lang }?.second ?: langs[0].second, onClick = { pick = "lang" })
                ModernSettingRow(Icons.Outlined.Tv, stringResource(R.string.tv_view), tvs.first { it.first == s.tv }.second, onClick = { pick = "tv" })
            }
            Group(stringResource(R.string.file_management)) {
                if (!LocalTv.current) ModernSettingRow(Icons.AutoMirrored.Outlined.ViewList, stringResource(R.string.default_view), views.first { it.first == s.grid }.second, onClick = { pick = "view" })
                ModernSettingRow(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort), sortName(s.sort), onClick = { pick = "sort" })
                ModernSettingRow(Icons.Outlined.Visibility, stringResource(R.string.hidden_files), onClick = { vm.prefs.update { it.copy(showHidden = !it.showHidden) } }) { Toggle(s.showHidden) }
                ModernSettingRow(Icons.Outlined.Delete, stringResource(R.string.trash), days.firstOrNull { it.first == s.trashDays }?.second, onClick = { pick = "trash" })
                if (s.trashDays > 0) ModernSettingRow(Icons.Outlined.DeleteForever, stringResource(R.string.ask_delete), sub = stringResource(R.string.ask_delete_sub), onClick = { vm.prefs.update { it.copy(askDelete = !it.askDelete) } }) { Toggle(s.askDelete) }
            }
            Group(stringResource(R.string.near)) {
                ModernSettingRow(Icons.Outlined.Sensors, stringResource(R.string.near_always), sub = stringResource(R.string.near_always_sub), onClick = { vm.prefs.update { it.copy(nearAlways = !it.nearAlways) }; if (vm.prefs.value.nearAlways) com.armageddon.yonetici.ops.NearbyService.start(vm.app) }) { Toggle(s.nearAlways) }
                ModernSettingRow(Icons.Outlined.FolderOpen, stringResource(R.string.save_place), sub = vm.placeName(com.armageddon.yonetici.ops.AppHost(vm.app).dest().path), onClick = { vm.choosePlace(R.string.save_place, R.string.near_save_here, "Download", com.armageddon.yonetici.ops.AppHost(vm.app).dest().path) { p -> vm.prefs.update { it.copy(nearDir = p) } } })
                if (s.trusted.isNotEmpty()) ModernSettingRow(Icons.Outlined.VerifiedUser, stringResource(R.string.near_trusted), s.trusted.size.toString(), sub = s.trusted.joinToString(", ") { it.substringAfter('|') }, onClick = { vm.dialog = Dialog.Confirm(R.string.near_trusted, forget, R.string.near_forget) { vm.prefs.update { it.copy(trusted = emptyList()) } } })
            }
            Group(stringResource(R.string.backups)) {
                ModernSettingRow(Icons.Outlined.FolderZip, stringResource(R.string.backup_place), sub = s.backupDir.ifEmpty { null }?.let { vm.placeName(it) } ?: stringResource(R.string.backup_unset), onClick = { vm.pickBackupDir() })
                ModernSettingRow(Icons.Outlined.AutoDelete, stringResource(R.string.backup_last), sub = stringResource(R.string.backup_last_sub), onClick = { vm.prefs.update { it.copy(backupLast = !it.backupLast) } }) { Toggle(s.backupLast) }
            }
            Group(stringResource(R.string.security)) {
                val title = stringResource(R.string.app_lock); val need = stringResource(R.string.need_screen_lock)
                ModernSettingRow(Icons.Outlined.Lock, title, sub = stringResource(R.string.app_lock_sub), onClick = {
                    if (!Bio.canLock(c)) vm.ops.say(need) else Bio.lock(c, title) { vm.prefs.update { it.copy(appLock = !it.appLock) } }
                }) { Toggle(s.appLock) }
                if (vm.vault.exists) {
                    val first = stringResource(R.string.unlock_first); val ft = stringResource(R.string.vault_finger); val cancel = stringResource(R.string.cancel); val none = stringResource(R.string.no_finger)
                    if (!LocalTv.current) ModernSettingRow(Icons.Outlined.Fingerprint, ft, onClick = {
                        when {
                            bioOn -> { vm.vault.bioRemove(); bioOn = false }
                            !vm.vaultOpen -> vm.ops.say(first)
                            !Bio.canStrong(c) -> vm.ops.say(none)
                            else -> runCatching { Bio.crypto(c, ft, cancel, vm.vault.bioEnrollCipher()) { ok -> runCatching { vm.vault.bioEnroll(ok); bioOn = true }.onFailure { vm.ops.say(vm.ops.errorText(it)) } } }.onFailure { vm.ops.say(none) }
                        }
                    }) { Toggle(bioOn) }
                    ModernSettingRow(Icons.Outlined.Password, stringResource(R.string.change_pin), onClick = { if (vm.vaultOpen) newPin = true else vm.ops.say(first) })
                }
            }
            Group(stringResource(R.string.other)) {
                ModernSettingRow(Icons.Outlined.Dns, stringResource(R.string.network), sub = stringResource(R.string.network_sub), onClick = { vm.open(Screen.Network) })
                if (vm.app.updater.allowed) {
                    ModernSettingRow(Icons.Outlined.Notifications, stringResource(R.string.update_auto), sub = stringResource(if (BuildConfig.TEST_CHANNEL) R.string.test_update_auto_sub else R.string.update_auto_sub), onClick = { vm.prefs.update { it.copy(updates = !it.updates) }; vm.app.updater.schedule() }) { Toggle(s.updates) }
                    ModernSettingRow(Icons.Outlined.SystemUpdate, stringResource(R.string.update_check), if (checking) "…" else "v" + BuildConfig.VERSION_NAME, onClick = { if (!checking) { checking = true; scope.launch { runCatching { withContext(Dispatchers.IO) { vm.app.updater.check() } }.onSuccess { if (it == null) vm.ops.say(latest) else vm.updateOpen = true }.onFailure { vm.ops.say(vm.ops.errorText(it)) }; checking = false } } })
                }
                if (BuildConfig.TEST_CHANNEL) ModernSettingRow(Icons.Outlined.History, stringResource(R.string.release_history), sub = "v" + BuildConfig.VERSION_NAME, onClick = { pick = "versions" })
                ModernSettingRow(Icons.Outlined.Info, stringResource(R.string.about), onClick = { vm.open(Screen.About) })
            }
        }
    }
}

/** Fikirleriyle katkıda bulunanlar. Ad, kişi istediği hâliyle ve izniyle yazılır. */
private val THANKS = listOf("Umut Avcılar (@umutavcilar)")

@Composable
fun AboutScreen(vm: Vm) = Box(Modifier.fillMaxSize()) {
    Mountains(Modifier.fillMaxWidth().height(400.dp), AboutFar, AboutNear, .5f, .5f)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar("", { vm.back() })
        BadgeLogo(132.dp)
        Text("Armageddon", Modifier.padding(top = 8.dp), color = ak.text, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.brand_second), color = ak.blueText, fontSize = 20.sp)
        Text("v" + BuildConfig.VERSION_NAME, Modifier.padding(top = 6.dp), color = ak.text, fontSize = 15.sp)
        Text(stringResource(R.string.slogan), Modifier.padding(top = 14.dp, bottom = 34.dp), color = ak.text, fontSize = 16.sp)
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SettingRow(Icons.Outlined.Policy, stringResource(R.string.privacy_policy), onClick = { vm.open(Screen.Privacy) })
            SettingRow(Icons.Outlined.Badge, stringResource(R.string.licenses), onClick = { vm.open(Screen.Licenses) })
        }
        if (THANKS.isNotEmpty()) Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            Text(stringResource(R.string.thanks), Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(THANKS.joinToString(", "), Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp), color = ak.text, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.thanks_features), Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 16.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 21.sp)
        }
        Text(stringResource(R.string.copyright), Modifier.padding(20.dp), color = ak.dim, fontSize = 13.sp)
    }
}

@Composable
fun LongText(vm: Vm, title: String, body: String) = Column(Modifier.fillMaxSize()) {
    TopBar(title, { vm.back() })
    val scroll = rememberScrollState()
    Column(Modifier.tvScroll(scroll).verticalScroll(scroll).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp)) { Text(body, color = ak.text, fontSize = 16.sp, lineHeight = 24.sp) }
}

@Composable
fun PermissionScreen(onGrant: () -> Unit, onMediaOnly: (() -> Unit)? = null) = Box(Modifier.fillMaxSize()) {
    Mountains(Modifier.fillMaxWidth().height(400.dp), AboutFar, AboutNear, .5f, .42f)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val wide = LocalTv.current
        Box(Modifier.padding(top = if (wide) 0.dp else 60.dp)) { BadgeLogo(if (wide) 96.dp else 140.dp) }
        Text(stringResource(R.string.perm_title), Modifier.padding(top = if (wide) 26.dp else 60.dp), color = ak.text, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.perm_text), Modifier.padding(top = 12.dp, bottom = 28.dp), color = ak.dim, fontSize = 16.sp, lineHeight = 23.sp)
        val first = remember { androidx.compose.ui.focus.FocusRequester() }
        val tv = LocalTv.current
        androidx.compose.runtime.LaunchedEffect(Unit) { if (tv) { kotlinx.coroutines.delay(200); runCatching { first.requestFocus() } } }
        MainBtn(stringResource(R.string.perm_button), onGrant, Modifier.fillMaxWidth().focusRequester(first))
        if (onMediaOnly != null) {
            Text(stringResource(R.string.perm_tv_missing), Modifier.padding(top = 24.dp, bottom = 6.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
            TextBtn(stringResource(R.string.perm_media_only), onMediaOnly)
        }
    }
}
