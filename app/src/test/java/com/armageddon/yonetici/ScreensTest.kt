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
import androidx.compose.ui.test.performScrollTo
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
        app.getSharedPreferences("release_history", 0).edit()
            .putInt("last_seen_code", BuildConfig.VERSION_CODE).commit()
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
    @Test fun sameFolderCopyOptions() {
        val f = put("aynı.txt")
        val d = Dialog.Conflicts(listOf(f), root, false, FileOps.inspect(listOf(f), root))
        var selected: Resolution? = null
        show { ConflictBox(d, {}) { selected = it[f] } }
        rule.onNodeWithText("Üzerine yaz").assertDoesNotExist()
        rule.onNodeWithText("İkisini de tut").performClick()
        rule.runOnIdle { assertEquals(Conflict.KEEP_BOTH, selected?.action) }
    }

    @Test fun apkVersionsBeforeInstall() {
        val f = put("Download/new.apk")
        val id = "com.example.viewer"
        fun pkg(code: Int) = android.content.pm.PackageInfo().apply {
            packageName = id
            applicationInfo = android.content.pm.ApplicationInfo().apply {
                packageName = id
                nonLocalizedLabel = "Video Player"
            }
            versionName = "1.$code"
            longVersionCode = code.toLong()
        }
        val pm = org.robolectric.Shadows.shadowOf(app.packageManager)
        pm.installPackage(pkg(7))
        pm.setPackageArchiveInfo(f.path, pkg(9))
        val item = FileItem.from(f)
        assertTrue(vm.view(item, listOf(item)))
        assertEquals(Dialog.Install(f), vm.dialog)
        show { InstallBox(vm, f) {} }
        see("Daha yeni sürüm")
        rule.onNodeWithText("1.7 (7)").assertExists()
        rule.onNodeWithText("1.9 (9)").assertExists()
        rule.onNodeWithText("VirusTotal raporunu görüntüle").performScrollTo().assertExists()
        shot("10_apk_surumu")
    }

    @Test fun localServersOnly() {
        val saved = Server(name = "Drive account", protocol = Protocol.GDRIVE, host = "", port = 443, path = "/", user = "unused", password = "")
        app.servers.save(saved)
        show { NetworkScreen(vm) }
        rule.onNodeWithText(saved.name).assertDoesNotExist()
        assertNotNull(app.servers.get(saved.id))
        rule.onNodeWithText("Sunucu ekle").assertExists()
        rule.onNodeWithText("Google Drive").assertDoesNotExist()
        assertEquals(listOf(Protocol.SMB, Protocol.FTP, Protocol.FTPS), serverProtocols)
    }

    @Test fun editHome() {
        show { HomeEditor(vm) {} }
        shot("01_duzenle")
        rule.onNodeWithText("Son dosyaları göster").performScrollTo().performClick()
        rule.onNodeWithText("Kaydet").performClick()
        rule.runOnIdle {
            assertFalse(vm.prefs.value.showRecents)
            assertTrue(vm.prefs.value.showVideos)
            assertTrue(vm.prefs.value.homeOrder.isNotEmpty())
        }
    }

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

    @Test fun partiallyVisibleFolderKeepsFilesAndOffersSavedGrants() {
        val path = File(root, "Android/data")
        File(path, "com.example.visible").mkdirs()
        val tree = android.provider.DocumentsContract.buildTreeDocumentUri(
            FolderGrants.AUTHORITY, "primary:Android/data/com.example.allowed")
        FolderGrants.rememberRead(app.contentResolver, tree, "primary", "Android/data")
        start()
        rule.runOnIdle { vm.openFolder(path.path) }
        until { rule.onAllNodesWithText("com.example.visible").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Klasör erişimi").performClick()
        until { rule.onAllNodesWithText("Android/data/com.example.allowed").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Klasör seç").assertExists()
        shot("32_klasor_erisimi")
        rule.onNodeWithContentDescription(app.getString(R.string.back)).performClick()
        rule.onNodeWithText("com.example.visible").assertExists()
    }

    @Test fun emptyObbOffersSystemAccessInsteadOfAnEmptyList() {
        val folder = File(root, "Android/obb").apply { mkdirs() }
        start()
        rule.runOnIdle { vm.openFolder(folder.path) }
        until { rule.onAllNodesWithText("Klasör seç").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Android/obb").assertExists()
        rule.onNodeWithText(app.getString(R.string.restricted_open)).assertExists()
        rule.onNodeWithText(app.getString(R.string.empty_folder)).assertDoesNotExist()
    }

    @Test @Config(qualifiers = TVQ) fun restrictedFolderOnTv() {
        show { androidx.compose.runtime.CompositionLocalProvider(LocalTv provides true) {
            RestrictedFolder(vm, "Android/obb", "primary") {}
        } }
        see("Klasör seç")
        rule.onNodeWithText("Android/obb").assertExists()
        rule.onNodeWithText(app.getString(R.string.restricted_open)).assertExists()
        shot("32_klasor_erisimi_tv")
    }

    @Test fun browseSelectTrashUndo() {
        // Explicit fast-trash preference: still supports the existing undo workflow.
        vm.prefs.update { it.copy(askDelete = false) }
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

    // --- Yakındakine gönder ---
    private val pc = com.armageddon.yonetici.ops.Peer("A".repeat(64), "Masaüstü", "Windows", "desktop", "192.168.1.12", 53317, true)
    private val box = com.armageddon.yonetici.ops.Peer("B".repeat(64), "Salon TV", "X96 Max", "tv", "192.168.1.34", 53317, true)
    private val phone = com.armageddon.yonetici.ops.Peer("C".repeat(64), "Ayşe'nin telefonu", "Samsung SM-A546B", "mobile", "192.168.1.27", 53317, true)
    private fun job(id: Int, inc: Boolean, p: String, st: com.armageddon.yonetici.ops.Step, n: Int = 1, done: Long = 0, total: Long = 0, speed: Long = 0, paths: List<String> = emptyList(), bad: Int = 0) = com.armageddon.yonetici.ops.Job(id, inc, p, n, total, st, "Tekne turu.mp4", 1, done, speed, bad, paths)
    private fun out(n: String, s: Long) = com.armageddon.yonetici.ops.Outgoing(n, s, "x/y") { ByteArray(0).inputStream() }
    private val S = com.armageddon.yonetici.ops.Step.DONE
    private fun near(send: Boolean) = com.armageddon.yonetici.ui.NearState(listOf(phone, pc, box),
        if (send) listOf(job(1, false, "Salon TV", com.armageddon.yonetici.ops.Step.RUNNING, 3, 320_000_000, 640_000_000, 24_500_000)) else listOf(job(3, true, "Masaüstü", S, 4, 88_000_000, 88_000_000, paths = listOf("/x")), job(2, false, "Ayşe'nin telefonu", com.armageddon.yonetici.ops.Step.REFUSED), job(1, true, "Salon TV", com.armageddon.yonetici.ops.Step.PARTIAL, 5, paths = listOf("/y"), bad = 2)),
        if (send) listOf(out("a.mp4", 600_000_000), out("b.jpg", 4_000_000), out("c.pdf", 1_000_000)) else emptyList(), "Redmi Note 13", "Dahili Hafıza › Download", !send, "192.168.1.20")
    @Test fun nearSend() { var to = ""; show { NearbyContent(near(true), NearActions(send = { to = it.name })) }; shot("60_yakin_gonder"); rule.onNodeWithText("Masaüstü").performClick(); assertEquals("Masaüstü", to) }
    @Test fun nearReceive() { show { NearbyContent(near(false), NearActions(pick = {})) }; shot("61_yakin_al") }
    @Test fun nearLight() { show(false) { NearbyContent(near(true), NearActions()) }; shot("61_yakin_acik") }
    @Test @Config(fontScale = 1.5f, qualifiers = "tr-w360dp-h740dp-xhdpi") fun nearBigText() { show { NearbyContent(near(true), NearActions()) }; shot("61_yakin_buyuk_yazi") }
    @Test @Config(qualifiers = TVQ) fun nearTv() { tv { TvFrame(vm.apply { tvGo(Tab.HOME, Screen.Nearby) }) { NearbyContent(near(false), NearActions()) } }; until { focused("Ayşe'nin telefonu") }; shot("62_yakin_tv") }
    @Test fun nearQr() { show { NearLinkContent("http://192.168.1.20:53318/ab12cd34ef", 3, 605_000_000, 1) {} }; shot("63_yakin_karekod") }
    private fun askOf(text: String? = null, known: Boolean = true) = com.armageddon.yonetici.ops.Ask(pc, known, listOf("Tekne turu.mp4" to 600_000_000L, "Tatil/IMG_1.jpg" to 4_000_000L, "Tatil/IMG_2.jpg" to 4_200_000L, "Kira sözleşmesi.pdf" to 900_000L, "e" to 5L, "f" to 5L).map { (n, z) -> com.armageddon.yonetici.ops.Offer(n, n, z, "", null, 0) }, text)
    @Test fun nearAsk() { var r: Pair<Boolean, Boolean>? = null; show { AskBox(askOf(), "Dahili Hafıza › Download") { a, b -> r = a to b } }; rule.waitForIdle(); shot("64_yakin_onay"); rule.onNodeWithText("Bu cihazdan hep sormadan al").performClick(); rule.onNodeWithText("Kabul et").performClick(); assertEquals(true to true, r) }
    @Test fun nearAskUnknown() { show { AskBox(askOf(known = false), "x") { _, _ -> } }; assertTrue(rule.onAllNodesWithText("Bu cihazdan hep sormadan al").fetchSemanticsNodes().isEmpty()) }
    @Test @Config(qualifiers = TVQ) fun nearAskTv() { var r: Boolean? = null; tv { AskBox(askOf(), "Dahili Hafıza › Download") { a, _ -> r = a } }; rule.waitForIdle(); shot("65_yakin_onay_tv"); assertNull(r); rule.onNodeWithText("Reddet").performClick(); assertEquals(false, r) }
    /** Motor ilk kez ana iş parçacığında kurulurken de tek kopya olmalı; yoksa istek bildirimi hiç çıkmaz. */
    @Test fun requestIsNotifiedWhenAppIsInBackground() {
        var a: com.armageddon.yonetici.ops.Nearby? = null; rule.runOnUiThread { a = app.nearby }; assertSame(a, app.nearby); app.front = false
        a!!.ask.value = askOf(); val nm = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        until { nm.allNotifications.any { it.extras.getString("android.title") == "Masaüstü dosya göndermek istiyor" && it.actions.size == 2 } }
        a.reply(a.ask.value!!, false); until { nm.allNotifications.isEmpty() }
    }
    @Test fun nearText() { show { AskBox(askOf("https://github.com/SamulVanunu/armageddon-yonetici"), "x") { _, _ -> } }; shot("66_yakin_yazi") }

    // --- Güncelleme ---
    private val rel = com.armageddon.yonetici.data.Release("1.4.0", "https://x", 13_000_000, "", "<!-- tr -->\n### Eklenenler\n- Bir yenilik\n- **İkinci** yenilik, biraz daha uzun bir açıklamayla\n<!-- en -->\n### Added\n- One thing")
    @Test fun updateCard() { show { Column { UpdateRow("1.4.0", Modifier, {}, {}); UpdateDialog(rel, 42, {}, {}) } }; shot("67_guncelleme"); assertEquals(listOf("Bir yenilik", "İkinci yenilik, biraz daha uzun bir açıklamayla"), rel.notes(true)); assertEquals(listOf("One thing"), rel.notes(false)) }
    @Test fun githubAnswer() {
        val o = org.json.JSONObject("""{"tag_name":"v1.10.0","draft":false,"prerelease":false,"body":"b","assets":[{"name":"a.aab","browser_download_url":"u0","size":1},{"name":"a.apk","browser_download_url":"u","size":7,"digest":"sha256:${"a".repeat(64)}"}]}""")
        val r = com.armageddon.yonetici.data.Release.github(o)!!; assertEquals("1.10.0", r.version); assertEquals("u", r.url); assertEquals(64, r.hash.length)
        assertTrue(com.armageddon.yonetici.data.Release.newer("1.10.0", "1.9.9")); assertFalse(com.armageddon.yonetici.data.Release.newer("1.3.0", "1.3.0")); assertNull(com.armageddon.yonetici.data.Release.github(o.put("draft", true)))
    }

    @Test fun aboutThanks() { show { AboutScreen(vm) }; shot("77_tesekkur"); rule.onNodeWithText("Uygulama desteği").assertExists(); rule.onNodeWithText("Umut Avcılar (@umutavcilar)").assertExists(); rule.onNodeWithText("Yeni özelliklere ve fikirleriyle geliştirmeye katkıda bulunduğu için teşekkür ederiz.").assertExists() }
    /** Sürüm notu uygulamadaki güncelleme penceresinde iki dilde de okunabilmeli. */
    @Test fun notesOfThisVersion() {
        val version = BuildConfig.VERSION_NAME.substringBefore('-')
        val f = File("../surumler/$version.md")
        assertTrue("Release notes exist for $version", f.isFile)
        val r = com.armageddon.yonetici.data.Release("x", "", 0, "", f.readText())
        assertTrue(r.notes(true).size >= 4)
        assertEquals(r.notes(true).size, r.notes(false).size)
        if (version == "1.3.3") {
            assertTrue(r.notes(true).any { "PDF görüntüleyici" in it })
            assertTrue(r.notes(false).any { "PDF viewer" in it })
            assertTrue(r.notes(true).any { "Silme onayı" in it })
            assertTrue(r.notes(false).any { "Delete confirmation" in it })
        }
    }

    // --- Tarayıcıdan al ---
    private val dropJob get() = com.armageddon.yonetici.ops.Job(9, true, "iPhone", 2, 640_000_000, com.armageddon.yonetici.ops.Step.RUNNING, "IMG_0412.MOV", 1, 320_000_000, 24_500_000)
    @Test fun drop() { show { NearDropContent("http://192.168.1.20:8080/ab12cd34ef", "192.168.1.20:8080", "4821", false, "Dahili Hafıza › Download", emptyList(), NearActions()) }; shot("72_tarayicidan_al") }
    @Test fun dropBusy() { show { NearDropContent("http://192.168.1.20:8080/ab12cd34ef", "192.168.1.20:8080", "4821", false, "Dahili Hafıza › Download", listOf(dropJob), NearActions()) }; rule.onNodeWithText("iPhone cihazından").assertExists(); shot("72_tarayicidan_geliyor") }
    @Test @Config(fontScale = 1.5f, qualifiers = "tr-w360dp-h740dp-xhdpi") fun dropBigText() { show { NearDropContent("http://192.168.100.200:8080/ab12cd34ef", "192.168.100.200:8080", "4821", false, "Dahili Hafıza › Download", emptyList(), NearActions()) }; shot("72_tarayicidan_buyuk_yazi") }
    @Test @Config(qualifiers = TVQ) fun dropTv() { tv { TvFrame(vm.apply { tvGo(Tab.HOME, Screen.NearDrop) }) { NearDropContent("http://192.168.1.34:8080/ab12cd34ef", "192.168.1.34:8080", "4821", false, "Dahili Hafıza › Download", emptyList(), NearActions()) } }; rule.waitForIdle(); shot("73_tarayicidan_tv") }
    @Test fun webAskCanStay() { var r: Pair<Boolean, Boolean>? = null; show { AskBox(com.armageddon.yonetici.ops.Ask(com.armageddon.yonetici.ops.Peer("", "iPhone", "", "mobile", "x", 0, false), false, askOf().files, null, true), "Dahili Hafıza › Download") { a, b -> r = a to b } }; rule.onNodeWithText("Bu ekran kapanana kadar sorma").performClick(); shot("74_iphone_onay"); rule.onNodeWithText("Kabul et").performClick(); assertEquals(true to true, r) }

    // --- Bulut ---
    private fun account(p: com.armageddon.yonetici.data.Protocol, n: String, u: String, h: String = "") = com.armageddon.yonetici.data.Server(name = n, protocol = p, host = h, port = p.port, path = "/", user = u, password = "x")
    private val accounts get() = run { listOf(account(com.armageddon.yonetici.data.Protocol.GDRIVE, "Google Drive", "ayse.yilmaz@example.com"), account(com.armageddon.yonetici.data.Protocol.WEBDAV, "Yandex Disk", "ayse.yilmaz", "https://webdav.yandex.com"), account(com.armageddon.yonetici.data.Protocol.SMB, "Ev bilgisayarı", "ayse", "192.168.1.12")) }
    private val offers get() = com.armageddon.yonetici.data.Protocol.entries.filter { it.cloud && it != com.armageddon.yonetici.data.Protocol.WEBDAV }
    @Test fun cloudAccounts() { var o: com.armageddon.yonetici.data.Server? = null; show { NetworkContent(accounts, 0, {}, {}, { o = it }, {}, {}) {} }; shot("80_bulut"); rule.onNodeWithText("ayse.yilmaz@example.com").performClick(); assertEquals("Google Drive", o!!.name) }
    @Test fun cloudUpload() { show { NetworkContent(accounts, 3, {}, {}, {}, {}, {}) {} }; rule.onNodeWithText("3 öğe yüklenecek. Hesabı seç.").assertExists(); shot("80_bulut_yukle") }
    @Test fun cloudEmpty() { show { NetworkContent(emptyList(), 0, {}, {}, {}, {}, {}) {} }; shot("80_bulut_bos") }
    @Test fun cloudAdd() { var p: com.armageddon.yonetici.data.Protocol? = null; show { AddBox(offers, {}, { p = it }, {}) {} }; shot("81_bulut_ekle"); rule.onNodeWithText("Dropbox").performClick(); assertEquals(com.armageddon.yonetici.data.Protocol.DROPBOX, p) }
    @Test @Config(fontScale = 1.5f, qualifiers = "tr-w360dp-h740dp-xhdpi") fun cloudAddBig() { show { AddBox(offers, {}, {}, {}) {} }; shot("81_bulut_ekle_buyuk") }
    @Test @Config(qualifiers = TVQ) fun cloudTv() { tv { TvFrame(vm.apply { tvGo(Tab.HOME, Screen.Network) }) { NetworkContent(accounts, 0, {}, {}, {}, {}, {}) {} } }; rule.waitForIdle(); shot("83_bulut_tv") }
    // --- Google Drive: bütün dosyalar ---
    private fun ri(n: String, d: Boolean = false, z: Long = 0, ext: String = "", link: String? = null, file: Boolean = true) = com.armageddon.yonetici.data.RemoteItem(n, d, z, 1_766_000_000_000, ext, link, file)
    private val mine get() = listOf(ri("Aile fotoğrafları", true), ri("Fatura ve sözleşmeler", true), ri("Bütçe 2026", ext = ".xlsx", link = "https://docs.google.com/x"), ri("Kira sözleşmesi.pdf", z = 1_240_000), ri("Köy düğünü.mp4", z = 842_000_000))
    private val quota get() = com.armageddon.yonetici.data.Quota("ayse.yilmaz@example.com", 9_878_424_780, 16_106_127_360, 0, true)
    private val noActs get() = CloudActions({}, {}, {}, {}, {}, {})
    @Composable private fun Drive(sel: Set<String> = emptySet(), clip: Boolean = false) = Column(Modifier.fillMaxSize()) { TopBar(if (sel.isEmpty()) "Google Drive" else "${sel.size} Seçildi", {}); DriveHead("ayse.yilmaz@example.com", quota, "/mine") {}
        Column(Modifier.weight(1f)) { mine.forEach { x -> RemoteRow(x, sel.isNotEmpty(), x.name in sel, {}, {}, {}) } }
        if (sel.isNotEmpty()) CloudSelectionBar(mine.filter { it.name in sel }, true, noActs) else if (clip) PasteBar(2, true, {}) {} }
    @Test fun driveList() { show { Drive() }; rule.onNodeWithText("Benimle paylaşılanlar").assertExists(); shot("85_drive") }
    @Test fun driveSelect() { show { Drive(setOf("Bütçe 2026", "Köy düğünü.mp4")) }; shot("85_drive_secim") }
    @Test fun driveMove() { show { Drive(clip = true) }; shot("85_drive_tasi") }
    @Test @Config(fontScale = 1.5f, qualifiers = "tr-w360dp-h740dp-xhdpi") fun driveBig() { show { Drive(setOf("Bütçe 2026")) }; shot("85_drive_buyuk") }
    @Test @Config(qualifiers = TVQ) fun driveTv() { tv { TvFrame(vm.apply { tvGo(Tab.HOME, Screen.Network) }) { Drive() } }; rule.waitForIdle(); shot("85_drive_tv") }
    @Test fun driveMenu() { var got = ""; show { CloudMenuSheet(mine[2], true, CloudActions({ got = "kopya" }, {}, {}, {}, {}, { got = it })) {} }; rule.waitForIdle(); shot("86_drive_menu"); rule.onNodeWithText("Google'da aç").performClick(); assertEquals("https://docs.google.com/x", got) }
    @Test @Config(qualifiers = TVQ) fun driveMenuTv() { tv { CloudMenuSheet(mine[3], true, noActs) {} }; rule.waitForIdle(); shot("86_drive_menu_tv") }
    @Test fun pickerRow() { var n = 0; show { NetworkContent(accounts, 0, {}, {}, {}, {}, {}, { n++ }) {} }; rule.onNodeWithText("Başka uygulamadan dosya al").performClick(); assertEquals(1, n); shot("87_secici") }
    @Test fun pickerEmpty() { show { NetworkContent(emptyList(), 0, {}, {}, {}, {}, {}, {}) {} }; rule.onNodeWithText("Başka uygulamadan dosya al").assertExists(); shot("87_secici_bos") }
    @Test fun addByApp() { var n = 0; show { AddBox(emptyList(), {}, {}, {}, { n++ }) {} }; shot("88_ekle_drive"); rule.onNodeWithText("Google Drive").performClick(); assertEquals(1, n) }
    /** Dosya seçicisinden gelen belge İndirilenler'e bozulmadan kaydedilir; yazılırken kesilirse yarım dosya kalmaz. */
    @Test fun pickedFiles() {
        val u = android.net.Uri.parse("content://deneme/1"); val sh = org.robolectric.Shadows.shadowOf(app.contentResolver); val b = ByteArray(300_000) { it.toByte() }; sh.registerInputStream(u, b.inputStream()); val d = File(root, "Download")
        com.armageddon.yonetici.data.Picked.fetch(app, listOf(u), d, Progress()); assertArrayEquals(b, d.listFiles()!!.single { it.name.startsWith("dosya") }.readBytes())
        sh.registerInputStream(u, b.inputStream()); val p = Progress().apply { cancelled = true }; assertTrue(runCatching { com.armageddon.yonetici.data.Picked.fetch(app, listOf(u), d, p) }.isFailure); assertTrue(d.list()!!.none { it.endsWith(".part") })
        val o = java.io.ByteArrayOutputStream(); sh.registerOutputStream(u, o); val f = File(root, "Download/gonder.bin").apply { writeBytes(b) }; com.armageddon.yonetici.data.Picked.send(app, f, u, Progress()); assertArrayEquals(b, o.toByteArray())
    }
    /** Gerçek ekran, sahte Drive sunucusu: iki hesap, bölümler, ad değiştirme, taşıma, kopyalama, indirme, yükleme, silme. */
    private fun driveApp(tv: Boolean, go: (Map<String, Fake>) -> Unit) {
        val names = listOf("ayse@example.com", "is@example.com"); val webs = names.associateWith { okhttp3.mockwebserver.MockWebServer() }
        val fakes = names.associateWith { n -> Fake(com.armageddon.yonetici.data.Protocol.GDRIVE).also { f -> webs[n]!!.dispatcher = f; webs[n]!!.start(); f.base = webs[n]!!.url("/") } }
        // İki hesabın istekleri anahtarına göre kendi sunucusuna gider.
        val front = okhttp3.mockwebserver.MockWebServer(); front.dispatcher = object : okhttp3.mockwebserver.Dispatcher() { override fun dispatch(r: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse = fakes.values.first { "Bearer " + it.token == r.getHeader("Authorization") }.dispatch(r) }; front.start()
        fakes.values.forEachIndexed { i, f -> f.token = "hesap$i"; f.base = front.url("/") }
        val c = com.armageddon.yonetici.data.Clouds(app, app.servers, com.armageddon.yonetici.data.Clouds.Ids(true, drive = front.url("/").toString().trimEnd('/')) { fakes[it]!!.token }, accountsEnabled = true)
        App::class.java.getDeclaredField("clouds\$delegate").apply { isAccessible = true }.set(app, lazyOf(c)); names.forEach { c.add(com.armageddon.yonetici.data.Protocol.GDRIVE, it, "") }
        try { go(fakes) } finally { app.servers.list().forEach(app.servers::remove); front.shutdown(); webs.values.forEach { it.shutdown() } }
    }
    private fun see(t: String) = until { rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(t: String) { see(t); rule.onAllNodesWithText(t).let { it[it.fetchSemanticsNodes().size - 1] }.performClick(); rule.waitForIdle() }
    private fun settled() { until { vm.ops.state.value == null }; rule.waitForIdle() }
    private fun menuOf(t: String) { see(t); rule.onNodeWithContentDescription(app.loc.getString(R.string.more_for, t)).performClick(); rule.waitForIdle() }
    @Test fun driveWhole() = driveApp(false) { all ->
        val f = all["ayse@example.com"]!!; val o = all["is@example.com"]!!; val t = f.put("Tatil", "root", true); f.put("Arşiv", "root", true); f.put("not.txt", t.id, false, "selam".toByteArray()); f.put("rapor.pdf", "root", false, ByteArray(5000)); f.put("Ortak iş", "yok", true).shared = true; o.put("İş dosyası.docx", "root", false, ByteArray(9)); f.put("Dükkân", "", true).also { f.drives[it.id] = it.name }
        start(); rule.runOnIdle { vm.open(Screen.Network) }; see("ayse@example.com"); rule.onNodeWithText("is@example.com").assertExists(); tap("ayse@example.com")
        see("Arşiv"); see("9,2 GB / 15 GB"); see("Ortak Drive'lar"); assertTrue(rule.onAllNodesWithText("İş dosyası.docx").fetchSemanticsNodes().isEmpty()); shot("89_drive_canli")
        tap("Benimle paylaşılanlar"); see("Ortak iş"); tap("Ortak Drive'lar"); see("Dükkân"); tap("Drive'ım")
        // Yazı kutulu pencere bu ortamda çalışmıyor; ad değiştirme ve yeni klasör sunucu testinde ve emülatörde denenir.
        menuOf("rapor.pdf"); shot("89_drive_canli_menu"); rule.onNodeWithText("Ad değiştir").assertExists(); tap("Kopyala"); rule.runOnIdle { vm.cloudClip = null }
        rule.runOnIdle { f.at("/rapor.pdf")!!.name = "yeni.pdf"; vm.ops.version.value++ }; see("yeni.pdf")
        // Taşıma
        menuOf("yeni.pdf"); tap("Taşı"); see("1 öğe taşınacak"); tap("Arşiv"); see("Drive'ım/Arşiv"); see("Yapıştır"); tap("Yapıştır"); until { f.at("/Arşiv/yeni.pdf") != null }; settled(); see("yeni.pdf"); assertNull(f.at("/yeni.pdf"))
        // Klasör kopyalama
        rule.runOnIdle { vm.cloudClip = null }; tap("Drive'ım"); menuOf("Tatil"); tap("Kopyala"); tap("Arşiv"); see("yeni.pdf"); tap("Yapıştır"); until { f.at("/Arşiv/Tatil/not.txt") != null }; settled(); assertNotNull(f.at("/Tatil/not.txt"))
        // İndirme ve silme
        menuOf("Tatil"); tap("İndir"); until { File(root, "Download/Tatil/not.txt").exists() }; settled(); assertEquals("selam", File(root, "Download/Tatil/not.txt").readText())
        see("Tatil"); menuOf("Tatil"); tap("Sil"); see("1 öğe Drive'ın çöp kutusuna gidecek. 30 gün içinde Drive'dan geri alabilirsin."); shot("89_drive_canli_sil"); tap("Sil"); until { f.at("/Arşiv/Tatil") == null }; settled(); assertNotNull(f.at("/Tatil/not.txt"))
        // Yükleme
        rule.runOnIdle { vm.clip = Clip(listOf(File(root, "Download/notlar.txt")), false) }; tap("Yapıştır"); until { f.at("/Arşiv/notlar.txt") != null }; settled()
        // İkinci hesap ayrı durur.
        rule.runOnIdle { vm.back(); vm.open(Screen.Network) }; tap("is@example.com"); see("İş dosyası.docx"); assertTrue(rule.onAllNodesWithText("Arşiv").fetchSemanticsNodes().isEmpty())
    }
    @Test @Config(qualifiers = TVQ) fun cloudCodeTv() { tv { LoginBox(com.armageddon.yonetici.data.Clouds.State.Code("https://www.microsoft.com/link", "HX4K9QWL")) {} }; shot("84_kod_tv") }

    // --- Silme ---
    @Test fun deletePreferenceAndActualFileMenuAreSafe() {
        val dir = File(root, "DeleteSmoke").apply { mkdirs() }
        val a = File(dir, "cancel_me.txt").apply { writeText("a") }
        val b = File(dir, "trash_me.txt").apply { writeText("b") }
        val c = File(dir, "permanent_me.txt").apply { writeText("c") }
        assertTrue("new installs ask by default", vm.prefs.value.askDelete)
        start()
        rule.runOnIdle { vm.tab = Tab.SETTINGS }
        rule.onNodeWithText("Silerken sor").performScrollTo().performClick()
        rule.runOnIdle { assertFalse(vm.prefs.value.askDelete); assertFalse(Prefs(app).value.askDelete) }
        rule.onNodeWithText("Silerken sor").performScrollTo().performClick()
        rule.runOnIdle {
            assertTrue(vm.prefs.value.askDelete)
            assertTrue(Prefs(app).value.askDelete)
            vm.onStop(); vm.onStart()
            vm.openFolder(dir.path)
        }
        menuOf(a.name)
        rule.onNodeWithText("Önce sorulur").assertExists()
        tap("Sil")
        see("Çöp kutusuna gider, oradan geri alabilirsin.")
        rule.runOnIdle { assertTrue(vm.dialog is Dialog.Delete); assertTrue(a.exists()) }
        tap("İptal")
        rule.runOnIdle { assertTrue(a.exists()); assertNull(vm.dialog) }

        menuOf(b.name); tap("Sil")
        see("Çöp kutusuna gider, oradan geri alabilirsin.")
        assertTrue(b.exists())
        tap("Sil")
        until { !b.exists() && vm.ops.state.value == null }
        assertTrue(Trash.list(vm.roots).any { it.content.name == b.name })
        assertTrue(a.exists())

        menuOf(c.name); tap("Sil")
        see("Çöp kutusuna gider, oradan geri alabilirsin.")
        assertTrue(c.exists())
        rule.onNodeWithText("Kalıcı sil").performClick()
        see("Çöp kutusuna gitmez, geri alınamaz.")
        rule.onNode(androidx.compose.ui.test.hasText("Kalıcı sil") and androidx.compose.ui.test.hasClickAction() and
            androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).performClick()
        until { !c.exists() && vm.ops.state.value == null }
        assertFalse(Trash.list(vm.roots).any { it.content.name == c.name })
        assertTrue(a.exists())
        val history = vm.ops.history.entries.value
        assertEquals(2, history.size)
        assertTrue(history.all { it.kind == HistoryKind.DELETE && it.status == HistoryStatus.COMPLETED })
        assertTrue(Trash.isManagedFolder(".armageddon_trash"))
        assertTrue(Trash.isManagedFolder(".armageddon_preview133_trash"))
        assertFalse(Trash.isManagedFolder("ordinary_trash"))
    }

    @Test fun pdfExternalViewIntentUsesReadOnlyContentUri() {
        val f = File(root, "Download/örnek.PDF").apply { writeText("%PDF-1.4") }
        val target = externalViewIntent(app, f.path)
        assertEquals(android.content.Intent.ACTION_VIEW, target.action)
        assertEquals("application/pdf", target.type)
        assertEquals("content", target.data!!.scheme)
        assertEquals(app.packageName + ".files", target.data!!.authority)
        assertEquals(target.data, target.clipData!!.getItemAt(0).uri)
        assertTrue(target.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, target.flags and android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    @Test fun deletingAsksWhenWanted() {
        start(); val f = File(root, "Download/sil.txt").apply { parentFile!!.mkdirs(); writeText("x") }; val g = File(root, "Download/kalici.txt").apply { writeText("x") }
        fun it(x: File) = FileItem(x.path, x.name, false, 1, 0)
        rule.runOnIdle { vm.prefs.update { it.copy(askDelete = true) }; vm.delete(listOf(it(f))) }; rule.waitForIdle(); assertTrue(f.exists()); shot("75_silerken_sor"); rule.onNodeWithText("Sil").performClick(); until { !f.exists() && vm.ops.state.value == null }
        assertEquals(listOf("sil.txt"), com.armageddon.yonetici.data.Trash.list(vm.roots).map { it.content.name })
        rule.runOnIdle { vm.delete(listOf(it(g))) }; rule.waitForIdle(); rule.onNodeWithText("Kalıcı sil").performClick(); rule.waitForIdle(); shot("75_silerken_kalici"); rule.onAllNodesWithText("Kalıcı sil")[0].assertExists(); rule.onNode(androidx.compose.ui.test.hasText("Kalıcı sil") and !androidx.compose.ui.test.hasAnySibling(androidx.compose.ui.test.isToggleable()) and androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).performClick()
        until { !g.exists() && vm.ops.state.value == null }; assertEquals(1, com.armageddon.yonetici.data.Trash.list(vm.roots).size)
    }
    @Test fun trashReminder() {
        val dir = File(root, "trash-fixture")
        val entry = com.armageddon.yonetici.data.TrashEntry(dir, File(dir, "file.txt"), "/original/file.txt", 0, 12)
        show { Box(Modifier.fillMaxSize()) { TrashRow(com.armageddon.yonetici.data.TrashStats.Ready(listOf(entry), 1, 12), Modifier, {}, {}) } }
        rule.onNodeWithText("1 dosya · toplam 12 B").assertExists()
        shot("76_cop_karti")
    }

    @Test fun trashCardHidesOnlyConfirmedEmpty() {
        show { TrashRow(com.armageddon.yonetici.data.TrashStats.Ready(emptyList(), 0, 0), Modifier, {}, {}) }
        rule.onNodeWithText("Çöp kutusu", ignoreCase = true).assertDoesNotExist()
    }

    @Test fun trashCardUnknownRemainsOpenable() {
        var opened = false
        show { TrashRow(com.armageddon.yonetici.data.TrashStats.Unknown, Modifier, { opened = true }, {}) }
        rule.onNodeWithText("Çöp kutusu içeriği ölçülemedi").assertExists().performClick()
        rule.runOnIdle { assertTrue(opened) }
    }

    // --- Uygulama yedeği ---
    @Test fun backupAsksPlaceThenSavesAll() {
        apps(); File(root, "apks/parca.apk").writeBytes(ByteArray(5000) { it.toByte() }); val sp = File(root, "apks/parca.apk")
        rule.onNodeWithText("Birden çok uygulama yedekle").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Sinema İzle").performClick(); rule.onNodeWithText("Not Defteri").performClick(); shot("68_yedek_sec")
        rule.onNodeWithText("Yedekle").performClick(); rule.waitForIdle(); shot("69_yedek_yeri")
        rule.onNodeWithText("Dahili Hafıza › Uygulama yedekleri").performClick()
        val d = File(root, "Uygulama yedekleri"); until { File(d, "Sinema İzle 1.0.apk").exists() && File(d, "Not Defteri 1.0.apk").exists() && vm.ops.state.value == null }
        assertEquals(42_000_000L, File(d, "Sinema İzle 1.0.apk").length()); assertFalse(vm.pickingApps); assertEquals(d.path, vm.prefs.value.backupDir)
        // Parçalı uygulama tek dosyada; ikinci kez yedeklenince yenisi yazılmaz.
        val a = Apps.list(app).first { it.pkg == "com.notdefteri" }.copy(splits = listOf(sp.path), code = 7); rule.runOnIdle { vm.backup(listOf(a)) }
        until { File(d, "Not Defteri 1.0.apks").exists() && vm.ops.state.value == null }; assertEquals(BackupInfo("com.notdefteri", 7), Backup.infoOf(app, File(d, "Not Defteri 1.0.apks")))
        java.util.zip.ZipFile(File(d, "Not Defteri 1.0.apks")).use { z -> assertEquals(setOf("armageddon.json", "base.apk", "parca.apk"), z.entries().asSequence().map { it.name }.toSet()); assertArrayEquals(sp.readBytes(), z.getInputStream(z.getEntry("parca.apk")).readBytes()) }
        assertNull(Backup.save(a, d, Progress())); assertEquals(3, d.list()!!.size)
        // Yalnız aynı uygulamanın eski yedeği silinir.
        val yeni = a.copy(version = "2.0", code = 8); File(d, "Not Defteri Pro 1.0.apks").writeBytes(ByteArray(3)); val f = Backup.save(yeni, d, Progress())!!
        Backup.dropOlder(yeni, d, f, Progress()) { if (it.name.startsWith("Not Defteri Pro")) BackupInfo("com.pro", 1) else if (it.name.endsWith("1.0.apk")) BackupInfo("com.notdefteri", 8) else Backup.infoOf(app, it) }
        assertEquals(setOf("Sinema İzle 1.0.apk", "Not Defteri 1.0.apk", "Not Defteri 2.0.apks", "Not Defteri Pro 1.0.apks"), d.list()!!.toSet())
    }
    @Test fun backupFolderCanBeChosen() {
        apps(); rule.runOnIdle { vm.pickBackupDir() }; rule.waitForIdle(); rule.onNodeWithText("Klasör seç…").performClick()
        until { rule.onAllNodesWithText("Documents").fetchSemanticsNodes().isNotEmpty() }; rule.onNodeWithText("Documents").performClick(); until { vm.tabs[0].path.endsWith("/Documents") }; rule.waitForIdle(); shot("70_klasor_sec")
        rule.onNodeWithText("Burayı seç").performClick(); rule.waitForIdle(); assertEquals(File(root, "Documents").path, vm.prefs.value.backupDir); assertEquals(Screen.Apps, vm.screen)
    }
    @Test fun bundleOpensInstaller() { start(); rule.runOnIdle { assertTrue(vm.view(item("Oyun.apks", 5), emptyList())) }; rule.waitForIdle(); shot("71_yedekten_kur"); assertTrue(vm.dialog is Dialog.Install); assertEquals(Kind.APK, kindOf("a.xapk")) }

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
        key(androidx.compose.ui.input.key.Key.DirectionDown); assertTrue(tvDefaults.any { focused(app.loc.getString(it.label)) })
        key(androidx.compose.ui.input.key.Key.DirectionDown); assertTrue(focused("Tekne turu.mp4")); shot("30_tv_ana")
        key(androidx.compose.ui.input.key.Key.DirectionRight); assertTrue(focused("Doğum günü.mkv"))
        key(androidx.compose.ui.input.key.Key.DirectionLeft, 2); assertTrue(focused("Ana Sayfa"))
    }

    /** Uygulamayı yalnız kumanda tuşlarıyla kullanır: klasöre gir, dosyayı sil, geri dön. */
    @Test @Config(qualifiers = TVQ) fun tvRemoteOnly() {
        val K = androidx.compose.ui.input.key.Key.Companion
        fun expect(stage: String, condition: () -> Boolean) {
            try { until(f = condition) } catch (e: Exception) { throw AssertionError("TV stage: $stage", e) }
        }
        vm.onStart(); expect("load volumes") { vm.volumes.isNotEmpty() }
        tv { Root(vm, {}, {}) }
        expect("home storage focus") { focused("Dahili Hafıza") }
        key(K.DirectionLeft); assertTrue(focused("Ana Sayfa"))
        key(K.DirectionDown); key(K.DirectionCenter)
        expect("initial directory focus") { focused("Android") }
        repeat(12) { if (!focused("Download")) key(K.DirectionDown) }
        assertTrue(focused("Download")); shot("31_tv_klasor")
        key(K.DirectionCenter)
        expect("Downloads opened") { vm.tabs[0].path.endsWith("/Download") && vm.lastFocus[vm.tabs[0].path] != null }
        repeat(12) { if (!focused("notlar.txt")) key(K.DirectionDown) }
        assertTrue(focused("notlar.txt")); shot("32_tv_dosya")
        key(K.DirectionRight); assertTrue(focused("Kopyala"))
        repeat(3) { key(K.DirectionDown) }; assertTrue(focused("Sil"))
        key(K.DirectionCenter)
        expect("delete confirmation on Cancel") { vm.dialog is Dialog.Delete && focused("İptal") }
        assertTrue(File(root, "Download/notlar.txt").exists())
        key(K.DirectionRight)
        assertTrue(focused("Sil"))
        key(K.DirectionCenter)
        expect("explicit confirmed trash") { !File(root, "Download/notlar.txt").exists() && vm.ops.state.value == null }
        rule.runOnIdle { vm.back() }
        expect("folder focus restored") { focused("Download") }
        rule.runOnIdle { vm.tvGo(Tab.SETTINGS) }; rule.waitForIdle(); shot("33_tv_ayarlar")
        rule.runOnIdle { vm.tvGo(Tab.HOME, Screen.Analysis) }; rule.waitForIdle(); shot("34_tv_analiz")
        rule.runOnIdle { vm.tvGo(Tab.HOME, Screen.Network) }; rule.waitForIdle(); shot("35_tv_ag")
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
        put("Movies/yeni.mp4", 5_000_000); put("DCIM/V3.lsav", 1_000_000); put("${Trash.DIR}/x/eski.mp4", 3_000_000)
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
        assertTrue(rule.onAllNodesWithText("Yedekle").fetchSemanticsNodes().isNotEmpty())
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
