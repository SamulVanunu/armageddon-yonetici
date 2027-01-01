package com.armageddon.yonetici

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.TvMode
import com.armageddon.yonetici.ui.*
import kotlinx.coroutines.flow.collectLatest

class MainActivity : AppCompatActivity() {
    private val vm by viewModels<Vm>()
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.onStart() }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val tv by lazy { when (vm.prefs.value.tv) { TvMode.ON -> true; TvMode.OFF -> false; TvMode.AUTO -> vm.app.looksLikeTv } }
    private var triedGrant by mutableStateOf(false)

    /** TV kutuları ekran yoğunluğunu farklı bildirir. Yazılar her TV'de aynı büyüklükte olsun diye 960 birime sabitlenir. */
    override fun attachBaseContext(base: Context) {
        val app = base.applicationContext as? App
        val on = app != null && when (app.prefs.value.tv) { TvMode.ON -> true; TvMode.OFF -> false; TvMode.AUTO -> app.looksLikeTv }
        val m = base.resources.displayMetrics
        val dpi = maxOf(m.widthPixels, m.heightPixels) * 160 / 960
        if (!on || kotlin.math.abs(dpi - m.densityDpi) * 20 < m.densityDpi) return super.attachBaseContext(base)
        super.attachBaseContext(base.createConfigurationContext(Configuration(base.resources.configuration).apply { densityDpi = dpi; screenWidthDp = m.widthPixels * 160 / dpi; screenHeightDp = m.heightPixels * 160 / dpi; smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp) }))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The launch theme supplies the OS starting window; never delay app startup.
        setTheme(R.style.Theme_Armageddon)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) take(intent)
        vm.app.updater.schedule(); Thread { runCatching { vm.app.updater.daily() } }.start()
        if (vm.prefs.value.nearAlways) com.armageddon.yonetici.ops.NearbyService.start(this)
        setContent {
            val s by vm.prefs.state.collectAsState()
            val dark = isDark(s.theme)
            val black = vm.screen is Screen.Images || vm.screen is Screen.Player
            LaunchedEffect(dark, black) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (dark || black) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
                enableEdgeToEdge(style, style)
            }
            // Kasa ve uygulama kilidi açıkken ekran görüntüsü ve son uygulamalar önizlemesi kapatılır.
            val secure = s.appLock || (vm.tab == Tab.VAULT && vm.screen == Screen.Main) || vm.vaultOpen
            SideEffect { if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            CompositionLocalProvider(LocalTv provides tv) { ArmageddonTheme(dark) { Root(vm, ::grant, ::allowNotify, if (tv && triedGrant) ::grantMedia else null, ::askUsb) } }
        }
    }

    override fun onStart() { super.onStart(); vm.onStart() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    /** Bildirimden ya da başka uygulamanın "Paylaş" menüsünden gelindi. */
    @Suppress("DEPRECATION")
    private fun take(i: Intent?) {
        when (i?.action) {
            UPDATE -> vm.updateOpen = true
            CLOUD -> if (vm.screen != Screen.Network && vm.screen !is Screen.Remote) vm.open(Screen.Network)
            NEARBY -> if (vm.screen != Screen.Nearby) vm.open(Screen.Nearby)
            Intent.ACTION_SEND -> vm.shared(listOfNotNull(runCatching { i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) }.getOrNull()), i.getStringExtra(Intent.EXTRA_TEXT))
            Intent.ACTION_SEND_MULTIPLE -> vm.shared(runCatching { i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) }.getOrNull().orEmpty(), null)
        }
    }
    companion object { const val UPDATE = "guncelleme"; const val NEARBY = "yakin"; const val CLOUD = "bulut" }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) vm.onStop() }

    private fun allowNotify() {
        if (Build.VERSION.SDK_INT >= 33 && !vm.app.getSharedPreferences("ui", 0).getBoolean("notify", false)) {
            vm.app.getSharedPreferences("ui", 0).edit().putBoolean("notify", true).apply()
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun grant() {
        triedGrant = true
        if (Build.VERSION.SDK_INT >= 30) {
            val ok = runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }.isSuccess ||
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }.isSuccess
            if (!ok) vm.ops.say(vm.app.loc.getString(R.string.no_setting_screen))
        } else ask.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    /** Bütün dosyalara erişim ekranı olmayan TV'ler için. */
    private fun grantMedia() = ask.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))

    private val pickUsb = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val q = vm.ops.usb.value ?: return@registerForActivityResult
        val uri = r.data?.data
        // Pencere hiç görünmeden geri döndüyse: "bir daha sorma" denmiştir ya da kutuda o pencere yoktur.
        val unseen = uri == null && android.os.SystemClock.elapsedRealtime() - usbAsked < 1500
        if (unseen && !usbTree) { usbTree = true; openUsb(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)); return@registerForActivityResult }
        vm.ops.usb.value = null
        if (uri != null && vm.app.saf.accept(uri, q.root)) q.retry() else vm.ops.say(vm.app.loc.getString(if (unseen) R.string.usb_unsupported else R.string.usb_denied))
    }
    private var usbAsked = 0L
    private var usbTree = false

    /** Android 7-9 tek dokunuşluk bir izin penceresi sunar; Android 10'da USB klasör seçicide işaretlenir. */
    @Suppress("DEPRECATION")
    private fun askUsb() {
        val q = vm.ops.usb.value ?: return
        val v = getSystemService(StorageManager::class.java).storageVolumes.firstOrNull { !it.isPrimary && it.uuid != null && it.uuid == java.io.File(q.root).name }
        val i = when {
            Build.VERSION.SDK_INT >= 29 && v != null -> v.createOpenDocumentTreeIntent()
            v != null -> v.createAccessIntent(null)
            else -> null
        } ?: Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        usbTree = Build.VERSION.SDK_INT >= 29 || i.action == Intent.ACTION_OPEN_DOCUMENT_TREE
        openUsb(i)
    }

    private fun openUsb(i: Intent) {
        usbAsked = android.os.SystemClock.elapsedRealtime()
        runCatching { pickUsb.launch(i) }.onFailure { vm.ops.usb.value = null; vm.ops.say(vm.app.loc.getString(R.string.usb_unsupported)) }
    }
}

@Composable
fun Root(vm: Vm, onGrant: () -> Unit, onLongOp: () -> Unit, onMediaOnly: (() -> Unit)? = null, onUsb: () -> Unit = {}) {
    val tv = LocalTv.current
    val c = LocalContext.current
    val snack = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf<FileItem?>(null) }
    val op by vm.ops.state.collectAsState()
    val noApp = stringResource(R.string.no_app)

    if (vm.appLocked) {
        val title = stringResource(R.string.unlock_app)
        val go = { if (Bio.canLock(c)) Bio.lock(c, title) { vm.appLocked = false } else vm.appLocked = false }
        LaunchedEffect(Unit) { go() }
        Box(Modifier.fillMaxSize().background(ak.bg)) { Empty(Icons.Rounded.Lock, stringResource(R.string.locked)) { Box(Modifier.padding(top = 16.dp)) { MainBtn(title, go) } } }
        return
    }
    if (!vm.access) { Box(Modifier.fillMaxSize().background(ak.bg)) { PermissionScreen(onGrant, onMediaOnly) }; return }

    LaunchedEffect(Unit) {
        vm.ops.messages.collectLatest { m ->
            val r = snack.showSnackbar(m.text, if (m.undo != null) vm.app.loc.getString(m.label) else null, duration = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) m.undo?.invoke()
        }
    }
    BackHandler(vm.canGoBack) { vm.back() }
    val usb by vm.ops.usb.collectAsState()
    if (usb != null) Box2(stringResource(R.string.usb_title), { vm.ops.usb.value = null }, { MainBtn(stringResource(R.string.go_on), onUsb) }) { Text(stringResource(if (Build.VERSION.SDK_INT >= 29) R.string.usb_text_pick else R.string.usb_text), fontSize = 16.sp) }
    LaunchedEffect(vm.limited) { if (vm.limited) vm.ops.say(vm.app.loc.getString(R.string.limited_note)) }

    val menu = remember { FileMenu({ f, all -> if (!vm.view(f, all) && !openExternal(c, f.path)) vm.ops.say(noApp) }, { sheet = it }) }
    CompositionLocalProvider(LocalFileMenu provides menu) {
        Box(Modifier.fillMaxSize().background(ak.bg)) {
            val s = vm.screen
            val body: @Composable () -> Unit = { when (s) {
                Screen.Main -> if (tv) when (vm.tab) { Tab.VAULT -> VaultScreen(vm); Tab.SETTINGS -> SettingsScreen(vm); else -> TvHome(vm) }
                else Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        when (vm.tab) { Tab.HOME -> HomeScreen(vm); Tab.CATEGORIES -> CategoriesScreen(vm); Tab.ANALYSIS -> AnalysisScreen(vm); Tab.VAULT -> VaultScreen(vm); Tab.SETTINGS -> SettingsScreen(vm) }
                    }
                    NavBar(vm.tab) { vm.tab = it }
                }
                Screen.Browser -> BrowserScreen(vm)
                is Screen.DualPane -> DualPaneScreen(vm, s.initial)
                is Screen.BatchRename -> BatchRenameScreen(vm, s.items, { vm.back() })
                Screen.OperationHistory -> OperationHistoryScreen(vm)
                Screen.Search -> SearchScreen(vm)
                is Screen.Files -> FilesScreen(vm, categoryName(s.cat), s.cat, s.cat != com.armageddon.yonetici.data.Category.LARGE, null) { vm.app.media.queryVisible(s.cat) }
                Screen.Favorites -> FilesScreen(vm, stringResource(R.string.favorites), "fav", false, stringResource(R.string.favorites_empty)) { vm.prefs.value.favorites.map { java.io.File(it) }.filter { it.exists() }.map { FileItem.from(it) } }
                Screen.TrashBin -> TrashScreen(vm)
                Screen.Duplicates -> DuplicatesScreen(vm)
                Screen.About -> AboutScreen(vm)
                Screen.Privacy -> LongText(vm, stringResource(R.string.privacy_policy), stringResource(R.string.privacy_text) + "\n\n" + stringResource(R.string.apk_report_notice))
                Screen.Licenses -> LongText(vm, stringResource(R.string.licenses), stringResource(R.string.licenses_text))
                Screen.Network -> NetworkScreen(vm)
                is Screen.Remote -> RemoteScreen(vm, s.server)
                is Screen.Images -> ImageScreen(vm, s)
                is Screen.Player -> PlayerScreen(vm, s)
                is Screen.Pdf -> PdfScreen(vm, s)
                is Screen.Text -> TextScreen(vm, s)
                is Screen.Arc -> ArchiveScreen(vm, s.path)
                Screen.Nearby -> NearbyScreen(vm)
                Screen.NearLink -> NearLinkScreen(vm)
                Screen.NearDrop -> NearDropScreen(vm)
                Screen.Analysis -> AnalysisScreen(vm)
                Screen.Apps -> AppsScreen(vm)
            } }
            if (tv && s !is Screen.Images && s !is Screen.Player && s !is Screen.Pdf && s !is Screen.Text) TvFrame(vm, body) else body()
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = if (tv) 220.dp else 12.dp, end = if (tv) 40.dp else 12.dp, bottom = if (tv) 26.dp else if (vm.screen == Screen.Main) 76.dp else 84.dp)) {
                SnackbarHost(snack) { d ->
                    Snackbar(d, containerColor = if (ak.dark) ak.cardHi else ak.text, contentColor = androidx.compose.ui.graphics.Color.White, actionColor = androidx.compose.ui.graphics.Color(0xFF7CB9FF), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                }
                op?.let { o ->
                    // Anlık işlemlerde pencere yanıp sönmesin.
                    var show by remember(o.title) { mutableStateOf(false) }
                    LaunchedEffect(o.title) { kotlinx.coroutines.delay(if (o.title == R.string.op_backup) 120 else 400); show = true; onLongOp() }
                    if (show && o.title == R.string.op_backup) BackupProgressCard(o) { vm.ops.cancel() }
                    else if (show) Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(o.title), Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                if (o.total > 0) Text(percent(o.fraction), color = ak.dim, fontSize = 15.sp)
                                TextBtn(stringResource(R.string.cancel), { vm.ops.cancel() })
                            }
                            if (o.total > 0) LinearProgressIndicator({ o.fraction }, Modifier.fillMaxWidth().padding(end = 10.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 10.dp))
                            if (o.canPause) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (o.rate > 0 && !o.paused && o.total > o.done) {
                                        Text(stringResource(R.string.speed_eta, size(o.rate), 1 + (o.total - o.done - 1) / o.rate),
                                            Modifier.weight(1f), color = ak.dim, fontSize = 13.sp)
                                    }
                                    TextBtn(stringResource(if (o.paused) R.string.continue_transfer else R.string.pause), { vm.ops.togglePause() })
                                }
                            }
                            Text(o.name, Modifier.padding(top = 6.dp), color = ak.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        }
                    }
                }
            }
            Dialogs(vm)
            NearbyAsk(vm, onLongOp)
            UpdateBox(vm)
            WhatsNew(vm, idle = vm.screen == Screen.Main && vm.tab == Tab.HOME && usb == null &&
                op == null && vm.dialog == null && !vm.updateOpen && sheet == null && !vm.vaultOpen)
            sheet?.let { f -> FileMenuSheet(vm, f) { sheet = null } }
        }
    }
}
