package com.armageddon.yonetici

import android.graphics.Bitmap
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import com.armageddon.yonetici.data.*
import com.armageddon.yonetici.ui.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Bilgisayardaki test ekranı dokunmatik sayılır; TV kutusu gibi davransın. */
private val remoteMode = object : androidx.compose.ui.input.InputModeManager {
    override val inputMode = androidx.compose.ui.input.InputMode.Keyboard
    override fun requestInputMode(inputMode: androidx.compose.ui.input.InputMode) = true
}
private const val TVQ = "tr-w960dp-h540dp-land-television-xhdpi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@Config(sdk = [35], qualifiers = "tr-w393dp-h851dp-xhdpi", application = App::class)
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as App
    private lateinit var root: File
    private lateinit var vm: Vm
    private val now = System.currentTimeMillis()

    private fun put(p: String, n: Int = 1200, days: Int = 0) = File(root, p).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(n)); setLastModified(now - days * 86_400_000L) }

    @Before fun setup() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AppOpsManager::class.java)).setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("ext")
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.storage.StorageManager::class.java)).addStorageVolume(org.robolectric.shadows.StorageVolumeBuilder("0", Environment.getExternalStorageDirectory(), "Dahili", android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED).setIsPrimary(true).build())
        org.robolectric.Shadows.shadowOf(app.packageManager).setPackagesForUid(android.os.Process.myUid(), app.packageName)
        root = Environment.getExternalStorageDirectory()
        listOf("Android", "DCIM", "Documents", "Games", "Movies", "Music", "Pictures").forEach { File(root, it).mkdirs() }
        put("DCIM/IMG_1.jpg"); put("Movies/video.mp4", 96_000); put("Movies/montaj.mp4", 50_000, 3); put("Music/a.mp3"); put("Documents/Fatura Kasım.pdf"); put("Documents/Bütçe 2026.xlsx", 40_000, 2)
        put("Download/Kira_sözleşmesi_2026_imzalı_son_hali_düzeltilmiş.pdf", 1_200_000); put("Download/Tatil.zip", 90_000, 5); put("Download/notlar.txt"); put("Download/uygulama.apk", 700_000, 9); put("Download/sunum.pptx", 14_000)
        vm = Vm(app)
    }

    private fun show(dark: Boolean = true, c: @Composable () -> Unit) = rule.setContent { ArmageddonTheme(dark) { Box(Modifier.fillMaxSize().background(ak.bg)) { c() } } }
    private fun shot(name: String) {
        rule.waitForIdle()
        val roots = rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes()
        val views = roots.map { (it.root as androidx.compose.ui.platform.ViewRootForTest).view }
        val w = views.maxOf { it.width }; val h = views.maxOf { it.height }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        rule.runOnUiThread {
            views.forEachIndexed { i, v ->
                if (i > 0) c.drawColor(0x99000000.toInt())
                c.save(); if (i > 0) c.translate((w - v.width) / 2f, (h - v.height) / 2f); v.draw(c); c.restore()
            }
        }
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun until(ms: Long = 8000, f: () -> Boolean) = rule.waitUntil(ms) { org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); f() }

    private val vols = listOf(Volume(VolumeType.INTERNAL, "", "/i", 256_000_000_000, 144_000_000_000), Volume(VolumeType.SD, "", "/s", 128_000_000_000, 96_000_000_000), Volume(VolumeType.USB, "", "/u", 64_000_000_000, 48_000_000_000))
    private fun item(n: String, s: Long, d: Int = 0) = FileItem("/x/$n", n, false, s, now - d * 86_400_000L)

    private fun home(dark: Boolean) = show(dark) { Column { Box(Modifier.weight(1f)) { HomeContent(vols, listOf(item("wallpaper.jpg", 2_400_000), item("video.mp4", 96_000_000), item("belge.pdf", 1_200_000, 2)), {}, {}, {}, {}, {}, {}, {}) }; NavBar(Tab.HOME) {} } }
    @Test fun homeDark() { home(true); shot("01_ana") }
    @Test fun homeLight() { home(false); shot("01_ana_acik") }
    @Test @Config(fontScale = 1.5f, qualifiers = "tr-w360dp-h740dp-xhdpi") fun homeBigText() { home(true); shot("01_ana_buyuk_yazi") }

    private fun analysis(dark: Boolean) = show(dark) {
        val t = LocalDate.now()
        AnalysisContent(vols[0], Usage(22_000_000_000, 31_000_000_000, 6_100_000_000, 1_900_000_000, 4_200_000_000), listOf(96L, 97, 101, 104, 103, 109, 112).mapIndexed { i, g -> t.minusDays(6L - i) to g * 1_000_000_000 },
            listOf(item("oyun_verisi.obb", 6_800_000_000), item("yedek.img", 4_100_000_000), item("video.mp4", 3_900_000_000)), 1_300_000_000, {}, {}, {})
    }
    @Test fun analysisDark() { analysis(true); shot("05_analiz") }
    @Test fun analysisLight() { analysis(false); shot("05_analiz_acik") }

    /** Gerçek uygulamayı açıp dokunarak gezer. */
    private fun start() { vm.onStart(); until { vm.volumes.isNotEmpty() }; rule.setContent { val s = vm.prefs.state; ArmageddonTheme(isDark(s.value.theme)) { Root(vm, {}, {}) } }; rule.waitForIdle() }

    @Test fun browseSelectTrashUndo() {
        start()
        rule.runOnIdle { vm.openFolder(vm.internalRoot) }
        until { rule.onAllNodesWithText("DCIM").fetchSemanticsNodes().isNotEmpty() }
        shot("02_klasorler")
        rule.onNodeWithText("Download").performClick()
        until { rule.onAllNodesWithText("notlar.txt").fetchSemanticsNodes().isNotEmpty() }
        shot("02_indirilenler")
        rule.runOnIdle { vm.toggle(FileItem.from(File(root, "Download/notlar.txt"))); vm.toggle(FileItem.from(File(root, "Download/Tatil.zip"))) }
        shot("03_secim")
        rule.onNodeWithText("Sil").performClick()
        until { !File(root, "Download/notlar.txt").exists() && rule.onAllNodesWithText("Geri al").fetchSemanticsNodes().isNotEmpty() }
        shot("03_geri_al")
        rule.onNodeWithText("Geri al").performClick()
        until { File(root, "Download/notlar.txt").exists() && File(root, "Download/Tatil.zip").exists() }
        rule.runOnIdle { vm.prefs.update { it.copy(grid = true) } }
        shot("02_izgara")
    }

    @Test fun copyPasteWithConflict() {
        put("Music/notlar.txt", 5)
        start()
        rule.runOnIdle { vm.openFolder("$root/Download"); vm.toClipboard(listOf(FileItem.from(File(root, "Download/notlar.txt"))), false); vm.openFolder("$root/Music") }
        rule.waitForIdle(); shot("02_yapistir")
        rule.onNodeWithText("Yapıştır").performClick()
        until { vm.dialog != null }
        shot("10_cakisma")
        rule.onNodeWithText("İkisini de tut").performClick()
        until { File(root, "Music/notlar (1).txt").exists() }
        assertEquals(5, File(root, "Music/notlar.txt").length())
    }

    @Test fun searchFinds() {
        start()
        rule.runOnIdle { vm.open(Screen.Search) }
        rule.onNode(hasSetTextAction()).performTextInput(".mp4")
        until { rule.onAllNodesWithText("montaj.mp4").fetchSemanticsNodes().isNotEmpty() }
        shot("04_arama")
    }

    @Test fun otherScreens() {
        start()
        shot("00_gercek_ana")
        rule.runOnIdle { vm.tab = Tab.CATEGORIES }; shot("06_kategoriler")
        rule.runOnIdle { vm.tab = Tab.SETTINGS }; shot("07_ayarlar")
        rule.runOnIdle { vm.open(Screen.About) }; shot("08_hakkinda")
        rule.runOnIdle { vm.back(); vm.open(Screen.Network) }; shot("09_ag")
        rule.runOnIdle { vm.back(); vm.open(Screen.Privacy) }; shot("08_gizlilik")
        rule.runOnIdle { vm.back(); vm.dialog = Dialog.Details(listOf(FileItem.from(File(root, "Download/notlar.txt")))) }; shot("10_ayrinti")
        rule.runOnIdle { vm.dialog = null; vm.view(FileItem.from(File(root, "Download/notlar.txt")), emptyList()) }; shot("11_metin")
    }

    /** Telefonun ayarları 28,1 GB boş gösteriyorsa ana sayfa da aynısını göstermeli. */
    @Test fun storageMatchesPhoneSettings() {
        val m = app.getSystemService(android.app.usage.StorageStatsManager::class.java)
        org.robolectric.Shadows.shadowOf(m).setStorageDeviceFreeAndTotalBytes(android.os.storage.StorageManager.UUID_DEFAULT, 28_100_000_000, 256_000_000_000)
        val v = Volumes.list(app).single { it.type == VolumeType.INTERNAL }
        assertEquals(227_900_000_000, v.used); assertEquals(256_000_000_000, v.total)
        start(); shot("14_depolama")
        assertTrue(rule.onAllNodesWithText("227,9 GB / 256 GB").fetchSemanticsNodes().isNotEmpty())
    }

    private fun zip(): File = File(root, "Download/Tatil fotoğrafları 2026.zip").also { z ->
        java.util.zip.ZipOutputStream(z.outputStream()).use { o ->
            fun e(n: String, k: Int) { o.putNextEntry(java.util.zip.ZipEntry(n)); o.write(ByteArray(k)); o.closeEntry() }
            repeat(6) { e("Tatil/Kaş/IMG_$it.jpg", 2000) }; e("Tatil/Kekova/a.jpg", 900); e("Tatil/Liman.jpg", 3800); e("Tatil/Tekne turu.mp4", 58000); e("Tatil/Otel rezervasyonu.pdf", 412); e("Tatil/notlar.txt", 20)
        }
    }

    @Test fun fileMenu() {
        val z = zip(); val menuFor = androidx.compose.runtime.mutableStateOf<FileItem?>(null)
        vm.onStart(); until { vm.volumes.isNotEmpty() }; vm.open(Screen.Files(Category.ZIP))
        rule.setContent { ArmageddonTheme(true) { Root(vm, {}, {}); menuFor.value?.let { FileMenuSheet(vm, it) {} } } }
        rule.runOnIdle { menuFor.value = FileItem.from(z) }
        shot("20_menu")
    }

    @Test fun archiveBrowseAndExtractPart() {
        val z = zip(); start()
        rule.runOnIdle { vm.view(FileItem.from(z), emptyList()) }
        until { rule.onAllNodesWithText("Tatil").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Tatil").performClick()
        until { rule.onAllNodesWithText("Kekova").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Liman.jpg öğesini seç").performClick()
        rule.onNodeWithContentDescription("Kaş öğesini seç").performClick()
        shot("21_zip_ici")
        rule.onNodeWithText("Çıkar").performClick()
        shot("22_cikar")
        rule.runOnIdle { val d = vm.dialog as Dialog.Extract; assertEquals("Tatil", d.base); vm.dialog = null; vm.extract(ExtractJob(d.file, d.picks, d.base, ""), z.parentFile!!, null) }
        until { File(root, "Download/Liman.jpg").exists() && File(root, "Download/Kaş/IMG_5.jpg").exists() }
        assertFalse(File(root, "Download/Kekova").exists()); assertFalse(File(root, "Download/notlar (1).txt").exists())
        rule.onNodeWithText("notlar.txt").performClick()
        until { vm.screen is Screen.Text }
        rule.runOnIdle { vm.back() }
        assertTrue(vm.screen is Screen.Arc)
    }

    @Test fun sendScreen() {
        show { SendContent(2, 61_800_000, listOf(com.armageddon.yonetici.ops.TvDevice("Armageddon X96", "192.168.1.34", 48217)), false, {}) { _, _, _, _ -> } }
        shot("23_gonder")
    }

    // --- TV ---
    private fun tv(dark: Boolean = true, c: @Composable () -> Unit) {
        rule.setContent { androidx.compose.runtime.CompositionLocalProvider(LocalTv provides true, androidx.compose.ui.platform.LocalInputModeManager provides remoteMode) { ArmageddonTheme(dark) { Box(Modifier.fillMaxSize().background(ak.bg)) { c() } } } }
    }
    private fun key(k: androidx.compose.ui.input.key.Key, n: Int = 1) = repeat(n) { rule.onRoot().performKeyInput { pressKey(k) }; rule.waitForIdle() }
    private fun focused(text: String) = rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText(text)) or (androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText(text))).fetchSemanticsNodes().isNotEmpty()

    @Test @Config(qualifiers = TVQ) fun tvHome() {
        val w = listOf(Watched("/x/Tekne turu.mp4", 1_300_000, 2_040_000, 3), Watched("/x/Doğum günü.mkv", 840_000, 3_120_000, 2), Watched("/x/Köy evi.mp4", 2_200_000, 2_500_000, 1))
        val v = listOf(Volume(VolumeType.INTERNAL, "", "/i", 16_000_000_000, 4_600_000_000), Volume(VolumeType.USB, "", "/u", 64_000_000_000, 22_000_000_000))
        tv { TvFrame(vm) { TvHomeContent(v, w, emptyList(), {}, {}, {}, {}) } }
        until { focused("Dahili Hafıza") }
        key(androidx.compose.ui.input.key.Key.DirectionDown); assertTrue(focused("Tekne turu.mp4")); shot("30_tv_ana")
        key(androidx.compose.ui.input.key.Key.DirectionRight); assertTrue(focused("Doğum günü.mkv"))
        key(androidx.compose.ui.input.key.Key.DirectionLeft, 2); assertTrue(focused("Ana Sayfa"))
    }

    /** Uygulamayı yalnız kumanda tuşlarıyla kullanır: klasöre gir, dosyayı sil, geri dön. */
    @Test @Config(qualifiers = TVQ) fun tvRemoteOnly() {
        val K = androidx.compose.ui.input.key.Key.Companion
        vm.onStart(); until { vm.volumes.isNotEmpty() }
        tv { Root(vm, {}, {}) }
        until { focused("Dahili Hafıza") }
        key(K.DirectionLeft); assertTrue(focused("Ana Sayfa"))
        key(K.DirectionDown); key(K.DirectionCenter)
        until { focused("Android") }
        repeat(12) { if (!focused("Download")) key(K.DirectionDown) }
        assertTrue(focused("Download")); shot("31_tv_klasor")
        key(K.DirectionCenter)
        until { vm.tabs[0].path.endsWith("/Download") && vm.lastFocus[vm.tabs[0].path] != null }
        repeat(12) { if (!focused("notlar.txt")) key(K.DirectionDown) }
        assertTrue(focused("notlar.txt")); shot("32_tv_dosya")
        key(K.DirectionRight); assertTrue(focused("Kopyala"))
        repeat(3) { key(K.DirectionDown) }; assertTrue(focused("Sil"))
        key(K.DirectionCenter)
        until { !File(root, "Download/notlar.txt").exists() }
        rule.runOnIdle { vm.back() }
        until { focused("Download") }
        rule.runOnIdle { vm.tvGo(Tab.SETTINGS) }; rule.waitForIdle(); shot("33_tv_ayarlar")
        rule.runOnIdle { vm.tvGo(Tab.HOME, Screen.Analysis) }; rule.waitForIdle(); shot("34_tv_analiz")
        rule.runOnIdle { vm.tvGo(Tab.HOME, Screen.Network) }; rule.waitForIdle(); shot("35_tv_ag")
    }

    @Test @Config(qualifiers = TVQ) fun tvReceive() {
        val s = com.armageddon.yonetici.ops.ReceiveState("482916", "192.168.1.34", 48217, listOf(com.armageddon.yonetici.ops.Incoming(2, "Köy evi.mp4", 640_000_000, 320_000_000, false), com.armageddon.yonetici.ops.Incoming(1, "Radyo uygulaması.apk", 18_000_000, 18_000_000, true)))
        tv { TvFrame(vm.apply { tvGo(Tab.HOME, Screen.Receive) }) { ReceiveContent(s, "Dahili Hafıza › Download", {}) {} } }
        until { focused("Yeni kod") }; shot("36_tv_al")
    }
    @Test @Config(qualifiers = TVQ) fun tvVaultAndMenu() {
        tv { TvFrame(vm.apply { tvGo(Tab.VAULT) }) { PinPad("12", app.getString(R.string.vault_intro), null, false, true, {}, {}, null) } }
        shot("37_tv_kasa")
    }
    @Test @Config(qualifiers = TVQ) fun tvMenu() { tv { FileMenuSheet(vm, FileItem.from(zip())) {} }; rule.waitForIdle(); shot("38_tv_menu") }
    @Test @Config(qualifiers = TVQ) fun tvPermission() { tv { PermissionScreen({}, {}) }; shot("39_tv_izin") }

    @Test fun vaultPad() {
        show { var p = "12"; PinPad(p, app.getString(R.string.vault_intro), null, false, true, {}, {}, {}) }
        shot("12_kasa")
    }
    @Test fun permission() { show { PermissionScreen({}) }; shot("13_izin") }
    @Test fun permissionLight() { show(false) { PermissionScreen({}) }; shot("13_izin_acik") }

    // 1.1.1
    @Test fun xiaomiFilesAreExplained() {
        put("MIUI/Gallery/cloud/secretAlbum/V1.lsav", 9000)
        start()
        val f = FileItem.from(File(root, "MIUI/Gallery/cloud/secretAlbum/V1.lsav"))
        rule.runOnIdle { vm.openFolder(f.file.parent!!) }
        until { rule.onAllNodesWithText("V1.lsav").fetchSemanticsNodes().isNotEmpty() }
        shot("20_lsav_liste")
        rule.onNodeWithText("V1.lsav").performClick()
        until { rule.onAllNodesWithText("Xiaomi gizli videosu").fetchSemanticsNodes().isNotEmpty() }
        shot("20_lsav")
        assertTrue(f.file.exists())
    }
    @Test fun vaultFileCanLeaveFromTheDialog() {
        val z = put("Download/Tatil2.zip", 5000); val l = put("DCIM/V2.lsav", 7000)
        java.security.Security.removeProvider("AndroidKeyStore"); java.security.Security.addProvider(FakeProvider())
        start()
        vm.vault.create("4821"); vm.vault.add(listOf(z, l), Progress())
        rule.runOnIdle { vm.vaultOpen = true; vm.tab = Tab.VAULT }
        until { rule.onAllNodesWithText("Tatil2.zip").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Tatil2.zip").performClick()
        rule.waitForIdle(); shot("21_kasa_zip")
        rule.onNodeWithText("Kasadan çıkar").performClick()
        until { z.exists() && vm.ops.state.value == null }
        assertEquals(5000, z.length())
        rule.onNodeWithText("V2.lsav").performClick()
        rule.waitForIdle(); shot("21_kasa_lsav")
        rule.onNodeWithText("Kasadan çıkar").performClick()
        until { l.exists() }
    }
    @Test fun storageRefreshCountsNewFiles() {
        start()
        rule.runOnIdle { vm.open(Screen.Analysis) }
        until { vm.usage != null && !vm.measuring }
        val before = vm.usage!!
        put("Movies/yeni.mp4", 5_000_000); put("DCIM/V3.lsav", 1_000_000); put(".armageddon_trash/x/eski.mp4", 3_000_000)
        rule.onNodeWithContentDescription("Yenile").performClick()
        until { vm.usage != before && !vm.measuring }
        assertEquals(before.videos + 6_000_000, vm.usage!!.videos)
        assertEquals(vm.usage, vm.prefs.lastUsage()!!.first)
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("Son güncelleme", substring = true)).fetchSemanticsNodes().isNotEmpty())
        shot("22_analiz_yenile")
    }
    private fun ps(audio: Boolean = false) = PlayState().apply { names = listOf("Kars gezisi 2026.mp4", "montaj.mp4", "Yayla.mp4"); index = 1; name = if (audio) "Bağlama kaydı.mp3" else names[0]; audioOnly = audio; playing = true; loading = false; position = 754_000; duration = 5_400_000; resumed = if (audio) null else 754_000 }
    private val pa = PlayAct({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    private val sky = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF7FA8C9), androidx.compose.ui.graphics.Color(0xFF38503B)))
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun playerWide() { show { Box(Modifier.fillMaxSize().background(sky)) { VideoControls(ps(), pa, null) } }; shot("23_video") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun playerSheet() { show { Box(Modifier.fillMaxSize().background(sky)) { VideoControls(ps(), pa, null, Sheet.SPEED) } }; shot("23_hiz") }
    @Test @Config(qualifiers = "tr-w360dp-h740dp-xhdpi") fun playerTall() { show { Box(Modifier.fillMaxSize().background(sky)) { VideoControls(ps(), pa, null) } }; shot("23_video_dik") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun playerError() { show { VideoControls(ps().apply { error = true; resumed = null }, pa, null) }; shot("23_hata") }
    @Test fun audioPlayer() { show { AudioControls(ps(true), pa) }; shot("24_ses") }
    @Test @Config(qualifiers = TVQ) fun audioPlayerTv() { show { androidx.compose.runtime.CompositionLocalProvider(LocalTv provides true) { AudioControls(ps(true), pa) } }; shot("24_ses_tv") }
    @Test @Config(qualifiers = TVQ) fun videoPlayerTv() { show { androidx.compose.runtime.CompositionLocalProvider(LocalTv provides true) { Box(Modifier.fillMaxSize().background(sky)) { VideoControls(ps(), pa, null) } } }; shot("24_video_tv") }

    private fun installApp(pkg: String, label: String, system: Boolean, launch: Boolean = false, kb: Int = 1000) {
        val apk = File(root, "apks/$pkg.apk").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(kb * 1000)) }
        val ai = android.content.pm.ApplicationInfo().apply {
            packageName = pkg; sourceDir = apk.path; publicSourceDir = apk.path
            flags = if (system) android.content.pm.ApplicationInfo.FLAG_SYSTEM else android.content.pm.ApplicationInfo.FLAG_INSTALLED
            nonLocalizedLabel = label
        }
        val pi = android.content.pm.PackageInfo().apply {
            packageName = pkg; versionName = "1.0"; applicationInfo = ai; lastUpdateTime = now; firstInstallTime = now
        }
        org.robolectric.Shadows.shadowOf(app.packageManager).installPackage(pi)
        if (launch) {
            val i = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            val ri = android.content.pm.ResolveInfo().apply { activityInfo = android.content.pm.ActivityInfo().apply { packageName = pkg; name = "$pkg.Main" } }
            org.robolectric.Shadows.shadowOf(app.packageManager).addResolveInfoForIntent(i, ri)
        }
    }
    private fun apps() {
        installApp("com.sinema.izle", "Sinema İzle", false, true, 42_000)
        installApp("com.notdefteri", "Not Defteri", false, true, 8_000)
        installApp("com.oyun.bulmaca", "Bulmaca Oyunu", false, false, 120_000)
        installApp("com.android.systemui", "Sistem arayüzü", true, false, 30_000)
        start(); rule.runOnIdle { vm.open(Screen.Apps) }
        until { rule.onAllNodesWithText("Sinema İzle").fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun appsScreen() {
        apps(); shot("30_uygulamalar")
        rule.onNodeWithText("Sinema İzle").performClick()
        rule.waitForIdle(); shot("31_uygulama_menu")
        assertTrue(rule.onAllNodesWithText("APK'sını kaydet").fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("Kaldır").fetchSemanticsNodes().isNotEmpty())
    }
    @Test fun appsSearchAndSystem() {
        apps()
        rule.onNode(hasSetTextAction()).performTextInput("bulmaca")
        until { rule.onAllNodesWithText("Sinema İzle").fetchSemanticsNodes().isEmpty() }
        assertTrue(rule.onAllNodesWithText("Bulmaca Oyunu").fetchSemanticsNodes().isNotEmpty())
        shot("32_uygulama_arama")
    }
    @Test @Config(qualifiers = TVQ) fun appsTv() {
        installApp("com.sinema.izle", "Sinema İzle", false, true, 42_000)
        installApp("com.oyun.bulmaca", "Bulmaca Oyunu", false, false, 120_000)
        vm.onStart(); until { vm.volumes.isNotEmpty() }; rule.runOnIdle { vm.open(Screen.Apps) }
        show { androidx.compose.runtime.CompositionLocalProvider(LocalTv provides true) { Column { Box(Modifier.weight(1f)) { AppsScreen(vm) } } } }
        until { rule.onAllNodesWithText("Sinema İzle").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodesWithText("Uygulama ara").fetchSemanticsNodes().isEmpty())
        shot("33_uygulamalar_tv")
    }
}
