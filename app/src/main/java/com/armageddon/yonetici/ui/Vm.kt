package com.armageddon.yonetici.ui

import android.app.Application
import android.os.Build
import android.os.Environment
import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.armageddon.yonetici.App
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.AppInfo
import com.armageddon.yonetici.data.Archives
import com.armageddon.yonetici.data.Backup
import com.armageddon.yonetici.data.extOf
import com.armageddon.yonetici.data.Category
import com.armageddon.yonetici.data.Collision
import com.armageddon.yonetici.data.Resolution
import com.armageddon.yonetici.data.Disk
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.hiddenByXiaomi
import com.armageddon.yonetici.data.FileOps
import com.armageddon.yonetici.data.HistoryKind
import com.armageddon.yonetici.data.HistoryStatus
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.data.PasswordNeeded
import com.armageddon.yonetici.data.Server
import com.armageddon.yonetici.data.Trash
import com.armageddon.yonetici.data.TrashEntry
import com.armageddon.yonetici.data.VaultItem
import com.armageddon.yonetici.data.Volume
import com.armageddon.yonetici.data.VolumeType
import com.armageddon.yonetici.data.Volumes
import com.armageddon.yonetici.data.WrongPassword
import com.armageddon.yonetici.data.ZipOps
import com.armageddon.yonetici.ops.Msg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Tab(@param:StringRes val label: Int) { HOME(R.string.tab_home), CATEGORIES(R.string.tab_categories), ANALYSIS(R.string.tab_analysis), VAULT(R.string.tab_vault), SETTINGS(R.string.tab_settings) }

sealed interface Screen {
    data object Main : Screen
    data object Browser : Screen
    data class DualPane(val initial: String) : Screen
    data class BatchRename(val items: List<FileItem>) : Screen
    data object OperationHistory : Screen
    data object Search : Screen
    data class Files(val cat: Category) : Screen
    data object Favorites : Screen
    data object TrashBin : Screen
    data object Duplicates : Screen
    data object About : Screen
    data object Privacy : Screen
    data object Licenses : Screen
    data object Network : Screen
    data class Remote(val server: Server) : Screen
    data class Images(val paths: List<String>, val index: Int, val secure: Boolean = false) : Screen
    data class Player(val paths: List<String>, val index: Int, val secure: Boolean = false,
        val fromCategory: Boolean = false) : Screen
    data class Pdf(val path: String, val secure: Boolean = false) : Screen
    data class Text(val path: String, val secure: Boolean = false) : Screen
    data class Arc(val path: String) : Screen
    data object Nearby : Screen
    data object NearLink : Screen
    data object NearDrop : Screen
    data object Analysis : Screen
    data object Apps : Screen
}

sealed interface Dialog {
    data class Rename(val item: FileItem) : Dialog
    data class Checksum(val file: File) : Dialog
    data object PdfTools : Dialog
    data class NewFolder(val dir: String) : Dialog
    data class NewFile(val dir: String) : Dialog
    data class Compress(val items: List<FileItem>) : Dialog
    data class Extract(val file: String, val picks: Set<String>, val base: String, val bytes: Long, val locked: Boolean, val password: String, val bad: Boolean = false) : Dialog
    data class Details(val items: List<FileItem>) : Dialog
    data class Conflicts(val files: List<File>, val dest: File, val move: Boolean, val collisions: List<Collision>) : Dialog
    data class Confirm(@param:StringRes val title: Int, val text: String, @param:StringRes val ok: Int, val danger: Boolean = false, val action: () -> Unit) : Dialog
    data class Delete(val files: List<File>) : Dialog
    data object SortMenu : Dialog
    /** Hazır yerlerden biri ya da "Klasör seç". */
    data class Place(@param:StringRes val title: Int, val options: List<Pair<String, String>>, val current: String, val pick: (String) -> Unit) : Dialog
    data class Install(val file: File) : Dialog
    /** Uygulamanın içinde açamadığı dosya; ne olduğu ve ne yapılacağı anlatılır. */
    data class CannotOpen(val name: String, val path: String?, val vault: VaultItem?) : Dialog
}

class BrowserTab(path: String) {
    var path by mutableStateOf(path)
    val history = mutableStateListOf<String>()
}
data class Clip(val files: List<File>, val cut: Boolean)
/** Bulutun içinde kopyalanacak ya da taşınacak öğeler; yalnız aynı hesapta yapıştırılır. */
data class CloudClip(val server: String, val dir: String, val items: List<com.armageddon.yonetici.data.RemoteItem>, val cut: Boolean)
/** "Yer seç" denince hedef klasör açılana kadar bekleyen çıkarma işi. */
/** Kullanıcı klasörleri gezip bir yer seçerken altta duran çubuk. */
class PlaceJob(@param:StringRes val text: Int, val run: (String) -> Unit)
data class ExtractJob(val file: String, val picks: Set<String>, val base: String, val password: String)

class Vm(application: Application) : AndroidViewModel(application) {
    val app = application as App
    val ops get() = app.ops
    val prefs get() = app.prefs
    val vault get() = app.vault

    var access by mutableStateOf(hasAccess()); private set
    var tab by mutableStateOf(Tab.HOME)
    val stack = mutableStateListOf<Screen>(Screen.Main)
    val screen get() = stack.last()
    var volumes by mutableStateOf<List<Volume>>(emptyList()); private set
    val selection = mutableStateMapOf<String, FileItem>()
    var selecting by mutableStateOf(false)
    var dialog by mutableStateOf<Dialog?>(null)
    var updateOpen by mutableStateOf(false)
    var clip by mutableStateOf<Clip?>(null)
    var cloudClip by mutableStateOf<CloudClip?>(null)
    var extractJob by mutableStateOf<ExtractJob?>(null)
    var placeJob by mutableStateOf<PlaceJob?>(null)
    /** Yakındaki cihaza gönderilmek üzere seçilenler. */
    val sentTo = HashMap<Int, com.armageddon.yonetici.ops.Peer>()
    var outgoing by mutableStateOf<List<com.armageddon.yonetici.ops.Outgoing>>(emptyList())
    /** Uygulamalar ekranında yedeklenmek üzere işaretlenenler. */
    val pickedApps = mutableStateMapOf<String, AppInfo>()
    var pickingApps by mutableStateOf(false)
    /** Arşiv açıkken doğru olduğu bilinen şifre. Yalnız bellekte durur. */
    val archivePasswords = HashMap<String, String>()
    /** TV'de listeye dönünce kumanda aynı satırda kalsın diye. */
    val lastFocus = HashMap<String, String>()
    /** Bütün dosyalara erişim ayarı olmayan TV'lerde yalnız medya gösterilir. */
    var limited by mutableStateOf(false)
    var pendingVault by mutableStateOf<List<FileItem>>(emptyList())
    val tabs = mutableStateListOf<BrowserTab>()
    var tabIndex by mutableIntStateOf(0)
    val listStates = HashMap<String, LazyListState>()
    val gridStates = HashMap<String, LazyGridState>()

    var vaultOpen by mutableStateOf(app.vault.unlocked)
    var appLocked by mutableStateOf(app.prefs.value.appLock)
    private var leftAt = 0L
    private var stopped = false

    init {
        // Arkadayken süren işlem bitince kasayı kilitle. Ekran kapalıyken arayüz çalışmadığı için burada izlenir.
        viewModelScope.launch { ops.state.collect { if (it == null && stopped) lockVault() } }
    }

    private fun str(@StringRes id: Int, vararg a: Any) = app.loc.getString(id, *a)

    fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() || (app.looksLikeTv && mediaOnly())
        else app.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun mediaOnly(): Boolean = (if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_VIDEO else android.Manifest.permission.READ_EXTERNAL_STORAGE)
        .let { app.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }

    fun onStart() {
        stopped = false; app.front = true
        access = hasAccess()
        limited = access && Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()
        if (leftAt > 0 && prefs.value.appLock && System.currentTimeMillis() - leftAt > 30_000) appLocked = true
        if (access) { refreshVolumes(); ops.version.value++ }
    }

    fun onStop() {
        stopped = true; app.front = false
        if (!appLocked) leftAt = System.currentTimeMillis()
        // Kasaya dosya taşınırken kilitleme; işlem bitince yukarıdaki izleyici kilitler.
        if (ops.state.value == null) lockVault()
    }

    fun lockVault() {
        if (!vault.unlocked && !vaultOpen) return
        vault.lock(); vaultOpen = false
        stack.removeAll { (it as? Screen.Images)?.secure == true || (it as? Screen.Player)?.secure == true || (it as? Screen.Pdf)?.secure == true || (it as? Screen.Text)?.secure == true }
    }

    /** Depolama analizi. Son sonuç saklanır, ekran açılınca beklemeden gösterilir. */
    var usage by mutableStateOf(prefs.lastUsage()?.first)
    var usageAt by mutableLongStateOf(prefs.lastUsage()?.second ?: 0L)
    var measuring by mutableStateOf(false); private set
    private var countedFor = -1
    val usageOld get() = usage == null || countedFor != ops.version.value

    /** Boş alanı yeniden okur ve dosyaları tek tek sayar; Android'in dizini geç güncellense de sayılar doğru olur. */
    fun refreshStorage(full: Boolean = true) {
        refreshVolumes()
        if (!full || measuring || !access) return
        measuring = true; val v0 = ops.version.value
        viewModelScope.launch {
            val from = System.currentTimeMillis()
            val (u, fresh) = withContext(Dispatchers.IO) { app.media.measure(internalRoot, limited) }
            usage = u; usageAt = System.currentTimeMillis(); prefs.saveUsage(u, usageAt)
            // Android'in henüz görmediği yeni dosyalar kategorilerde ve son dosyalarda da çıksın.
            if (fresh.isNotEmpty()) android.media.MediaScannerConnection.scanFile(app, fresh.toTypedArray(), null, null)
            kotlinx.coroutines.delay((700 - (System.currentTimeMillis() - from)).coerceAtLeast(if (fresh.isNotEmpty()) 600 else 0))
            // Sayım sürerken dosyalar değiştiyse sonuç eskimiştir, ekran yeniden saydırır.
            if (ops.version.value == v0) { ops.version.value++; countedFor = ops.version.value }
            measuring = false
        }
    }
    /** Ekran açıkken boş alan kendiliğinden güncellenir. */
    suspend fun watchVolumes() {
        while (true) { kotlinx.coroutines.delay(10_000); val v = withContext(Dispatchers.IO) { Volumes.list(app) }; if (v.isNotEmpty() && v != volumes) volumes = v }
    }

    val roots get() = volumes.map { it.root }
    val internalRoot get() = volumes.firstOrNull { it.type == VolumeType.INTERNAL }?.root ?: Environment.getExternalStorageDirectory().path

    fun refreshVolumes() {
        viewModelScope.launch {
            val v = withContext(Dispatchers.IO) {
                Volumes.list(app).also { l ->
                    val extra = l.filter { it.type != VolumeType.INTERNAL }.map { it.root }
                    app.media.removable = extra; app.saf.detect(extra)
                }
            }
            volumes = v
            v.firstOrNull { it.type == VolumeType.INTERNAL }?.let { prefs.recordUsage(it.used) }
            val days = prefs.value.trashDays
            withContext(Dispatchers.IO) { runCatching { Trash.purgeOld(v.map { it.root }, days) } }
        }
    }

    // Gezinme
    /** Arşivde açık klasör ve arama; içinden dosya açıp dönünce aynı yerde kalınır. */
    val arcPlace = HashMap<String, Pair<String, String?>>()
    fun open(s: Screen) { clearSelection(); if (s is Screen.Arc) arcPlace.remove(s.path); stack.add(s) }
    fun back() {
        if (selecting) return clearSelection()
        if (pickingApps && screen == Screen.Apps) { pickingApps = false; pickedApps.clear(); return }
        if (screen == Screen.Nearby) outgoing = emptyList()
        if (screen is Screen.Arc || screen is Screen.Remote) viewModelScope.launch(Dispatchers.IO) { app.peekDir.deleteRecursively() }
        if (screen == Screen.Browser) {
            val t = tabs.getOrNull(tabIndex)
            if (t != null && t.history.isNotEmpty()) { t.path = t.history.removeAt(t.history.lastIndex); return }
        }
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = Tab.HOME
    }
    val canGoBack get() = selecting || stack.size > 1 || tab != Tab.HOME

    fun openFolder(path: String) {
        if (screen == Screen.Browser) {
            val t = tabs[tabIndex]
            if (t.path != path) { t.history.add(t.path); t.path = path }
            clearSelection()
        } else {
            stack.remove(Screen.Browser)
            if (tabs.isEmpty()) { tabs.add(BrowserTab(path)); tabIndex = 0 }
            else tabs[tabIndex].let { it.path = path; it.history.clear() }
            open(Screen.Browser)
        }
    }
    fun newTab(path: String) { tabs.add(BrowserTab(path)); tabIndex = tabs.lastIndex; clearSelection() }
    fun closeTab(i: Int) {
        if (tabs.size == 1) return
        tabs.removeAt(i); if (tabIndex >= tabs.size || tabIndex > i) tabIndex = (tabIndex - 1).coerceAtLeast(0); clearSelection()
    }

    // Seçim
    fun clearSelection() { selection.clear(); selecting = false }
    fun toggle(i: FileItem) {
        if (selection.remove(i.path) == null) selection[i.path] = i
        selecting = selection.isNotEmpty()
    }
    fun startSelecting() { selecting = true }
    fun selectAll(items: List<FileItem>) { items.forEach { selection[it.path] = it }; selecting = selection.isNotEmpty() }
    private fun files(items: List<FileItem>) = items.map { it.file }

    // İşlemler
    fun toClipboard(items: List<FileItem>, cut: Boolean) {
        clip = Clip(files(items), cut); cloudClip = null
        clearSelection()
        if (screen != Screen.Browser && screen !is Screen.Remote) openFolder(internalRoot)
    }

    /** Dosyalar kopyalanmış sayılır, hesap ve klasör seçilince oraya yüklenir. */
    fun toCloud(items: List<FileItem>) { clip = Clip(files(items), false); cloudClip = null; clearSelection(); open(Screen.Network) }

    /** Android'in dosya seçicisinden gelenler İndirilenler'e kaydedilir. */
    fun fetchPicked(uris: List<android.net.Uri>) { val d = File(internalRoot, "Download"); ops.run(R.string.op_downloading, { _: Unit -> Msg(app.loc.getString(R.string.downloaded, d.name)) }) { p -> com.armageddon.yonetici.data.Picked.fetch(app, uris, d, p) } }
    fun sendPicked(f: File, to: android.net.Uri) = ops.run(R.string.op_uploading, { _: Unit -> Msg(app.loc.getString(R.string.picker_saved, f.name)) }) { p -> com.armageddon.yonetici.data.Picked.send(app, f, to, p) }

    /** Google belgesi kendi uygulamasında, yoksa tarayıcıda açılır. */
    fun openLink(url: String) { runCatching { app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url).also { require(it.scheme == "https") }).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { say(R.string.open_link_tv) } }

    /** Buluttaki dosyayı geçici olarak indirip gösterir. Büyük dosya önce telefona indirilmelidir. */
    fun peekRemote(s: Server, path: String, item: com.armageddon.yonetici.data.RemoteItem) {
        if (com.armageddon.yonetici.data.kindOf(item.name) !in listOf(Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT) || item.size > 300_000_000) return say(if (item.size > 300_000_000) R.string.peek_big else R.string.peek_download)
        ops.run(R.string.op_opening, { f: File -> showPeek(f); null }) { p ->
            val dir = File(app.peekDir, Integer.toHexString((s.id + path).hashCode())).apply { deleteRecursively(); mkdirs() }
            app.clouds.open(s).use { com.armageddon.yonetici.data.RemoteOps.download(it, path.substringBeforeLast('/').ifEmpty { "/" }, listOf(item), dir, p) }
            p.touched.clear(); dir.listFiles()!!.first()
        }
    }
    private fun showPeek(f: File) = when (com.armageddon.yonetici.data.kindOf(f.name)) {
        Kind.IMAGE -> open(Screen.Images(listOf(f.path), 0, true))
        Kind.VIDEO, Kind.AUDIO -> open(Screen.Player(listOf(f.path), 0, true))
        Kind.PDF -> open(Screen.Pdf(f.path, true))
        Kind.TEXT -> open(Screen.Text(f.path, true))
        else -> say(R.string.peek_unsupported)
    }

    fun paste(dest: String) {
        val c = clip ?: return
        val d = File(dest)
        viewModelScope.launch {
            val plan = try {
                withContext(Dispatchers.IO) {
                    val files = c.files.distinct().filterNot { c.cut && it.parentFile?.canonicalFile == d.canonicalFile }
                    Dialog.Conflicts(files, d, c.cut, FileOps.inspect(files, d))
                }
            } catch (e: java.io.IOException) {
                runCatching { ops.history.append(if (c.cut) HistoryKind.MOVE else HistoryKind.COPY, HistoryStatus.FAILED) }
                ops.say(ops.errorText(e))
                return@launch
            }
            if (clip !== c || dialog != null) return@launch
            if (plan.files.isEmpty()) { clip = null; say(R.string.same_destination) }
            else if (plan.collisions.isEmpty()) transfer(plan, emptyMap())
            else dialog = plan
        }
    }

    fun transfer(plan: Dialog.Conflicts, choices: Map<File, Resolution>) {
        clip = null
        ops.run(if (plan.move) R.string.op_moving else R.string.op_copying, { results: Map<File, File> ->
            if (plan.move) results.forEach { (src, dst) -> prefs.moved(src.path, dst.path) }
            val count = results.size
            val skipped = plan.files.size - count
            val message = app.loc.resources.getQuantityString(if (plan.move) R.plurals.moved else R.plurals.copied, count, count)
            Msg(if (skipped == 0) message else message + " " + str(R.string.skip_count, skipped))
        }, canPause = true, history = if (plan.move) HistoryKind.MOVE else HistoryKind.COPY) { p -> FileOps.transfer(plan.files, plan.dest, plan.move, plan.collisions, choices, p) }
    }

    fun delete(items: List<FileItem>) {
        // Snapshot the current preference at the user's tap. Both single and multi-select
        // use this gate; a pending confirm is never treated as an ordinary quick-trash.
        if (items.isEmpty() || dialog != null) return
        val settings = prefs.value
        if (settings.trashDays == 0) return deleteForever(items)
        val list = files(items).distinct()
        clearSelection()
        if (settings.askDelete) dialog = Dialog.Delete(list) else toTrash(list)
    }
    /** Çöp kutusuna uğramadan siler; her zaman onay ister. */
    fun deleteForever(items: List<FileItem>) {
        if (items.isEmpty() || dialog != null) return
        val list = files(items).distinct()
        clearSelection()
        dialog = Dialog.Confirm(R.string.delete_forever, app.loc.resources.getQuantityString(R.plurals.delete_forever_text, list.size, list.size), R.string.delete, true) { erase(list) }
    }
    fun erase(list: List<File>) = ops.run(R.string.op_deleting, { _: Unit -> Msg(str(R.string.deleted_forever)) }, history = HistoryKind.DELETE) { p -> list.forEach { p.file(it.name); FileOps.deleteTree(it, p) } }
    fun toTrash(list: List<File>) = ops.run(R.string.op_deleting, { e: List<TrashEntry> ->
        Msg(app.loc.resources.getQuantityString(R.plurals.trashed, e.size, e.size)) { restore(e, quiet = true) }
    }, history = HistoryKind.DELETE) { p -> Trash.put(list, roots, p) }

    fun restore(e: List<TrashEntry>, quiet: Boolean = false) =
        ops.run(R.string.op_restoring, { _: List<File> -> if (quiet) null else Msg(app.loc.resources.getQuantityString(R.plurals.restored, e.size, e.size)) }, history = HistoryKind.RESTORE) { p -> Trash.restore(e, p) }

    fun purge(e: List<TrashEntry>) = ops.run(R.string.op_deleting, { _: Unit -> Msg(str(R.string.deleted_forever)) }, history = HistoryKind.DELETE) { p -> Trash.purge(e, p) }

    fun rename(item: FileItem, name: String) {
        clearSelection()
        ops.run(R.string.op_renaming, { f: File -> prefs.moved(item.path, f.path); null }, history = HistoryKind.RENAME) { p ->
            FileOps.rename(item.file, name).also { p.touched += item.path; p.touched += it.path }
        }
    }

    fun create(dir: String, name: String, folder: Boolean) = ops.run(R.string.op_working, { _: Unit -> null }) { p ->
        val f = File(dir, name)
        if (f.exists()) throw FileAlreadyExistsException(f)
        if (folder) { if (!Disk.mkdirs(f)) throw java.io.IOException(f.name) } else Disk.output(f).close()
        p.touched += f.path
    }

    fun compress(items: List<FileItem>, name: String) {
        val dir = items.first().file.parentFile!!
        clearSelection()
        ops.run(R.string.op_zipping, { f: File -> Msg(str(R.string.zipped, f.name)) }) { p ->
            FileOps.freeName(dir, if (name.endsWith(".zip", true)) name else "$name.zip").also { ZipOps.create(files(items), it, p) }
        }
    }

    /** [folder] doluysa önce o adla yeni klasör açılır. */
    fun extract(job: ExtractJob, dest: File, folder: String?) {
        extractJob = null
        val f = File(job.file)
        ops.run(R.string.op_unzipping, { out: File ->
            if (job.password.isNotEmpty()) archivePasswords[job.file] = job.password
            Msg(str(R.string.unzipped, volumes.firstOrNull { it.root == out.path }?.label ?: out.name))
        }, { e ->
            // Yanlış şifrede pencere yeniden açılır, seçim kaybolmaz.
            if (e is WrongPassword || e is PasswordNeeded) { dialog = Dialog.Extract(job.file, job.picks, job.base, -1, true, "", e is WrongPassword); true } else false
        }) { p ->
            val d = if (folder != null) FileOps.freeName(dest, folder, true) else dest
            try { Archives.extract(f, job.password.ifEmpty { null }, d, job.picks, job.base, p); d }
            catch (t: Throwable) { if (folder != null && d.exists()) Disk.deleteAll(d); throw t }
        }
    }

    /** Arşivdeki dosyayı çıkarmadan gösterir. */
    fun peek(archive: String, entry: String, needPassword: () -> Unit) {
        ops.run(R.string.op_opening, { f: File ->
            showPeek(f)
            null
        }, { e -> if (e is WrongPassword || e is PasswordNeeded) { needPassword(); true } else false }) { p ->
            Archives.peek(File(archive), archivePasswords[archive], entry, app.peekDir, p)
        }
    }
    private fun say(@StringRes id: Int) = ops.say(str(id))

    /** Seçilen dosya ve klasörlerle gönderme ekranını açar. */
    fun near(items: List<FileItem>) {
        val l = files(items); clearSelection()
        viewModelScope.launch {
            outgoing = withContext(Dispatchers.IO) { com.armageddon.yonetici.ops.Nearby.of(l) }
            if (outgoing.isEmpty() && l.isNotEmpty()) say(R.string.near_empty) else if (screen != Screen.Nearby) open(Screen.Nearby)
        }
    }
    /** Başka uygulamadan "Paylaş" ile gelenler. Yalnız içerik adresleri kabul edilir; kendi özel dosyalarımız dışarı istenemez. */
    fun shared(uris: List<android.net.Uri>, text: String?) {
        viewModelScope.launch {
            val l = withContext(Dispatchers.IO) { uris.filter { it.scheme == "content" && it.authority != app.packageName + ".files" }.mapNotNull { u -> runCatching { incoming(u) }.getOrNull() } }
            outgoing = l.ifEmpty { listOfNotNull(text?.takeIf { it.isNotBlank() }?.let { com.armageddon.yonetici.ops.Nearby.text(it) }) }
            if (outgoing.isEmpty()) say(R.string.near_empty) else if (screen != Screen.Nearby) open(Screen.Nearby)
        }
    }
    private fun incoming(u: android.net.Uri): com.armageddon.yonetici.ops.Outgoing {
        val cr = app.contentResolver; var name: String? = null; var size = -1L
        cr.query(u, null, null, null, null)?.use { q -> if (q.moveToFirst()) { q.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME).let { if (it >= 0) name = q.getString(it) }; q.getColumnIndex(android.provider.OpenableColumns.SIZE).let { if (it >= 0 && !q.isNull(it)) size = q.getLong(it) } } }
        val type = cr.getType(u) ?: "application/octet-stream"
        val n = (name ?: u.lastPathSegment?.substringAfterLast('/') ?: "dosya").let { if ('.' in it) it else it + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { e -> ".$e" } ?: "") }
        if (size <= 0) size = runCatching { cr.openAssetFileDescriptor(u, "r")?.use { it.length } }.getOrNull() ?: -1
        if (size > 0) return com.armageddon.yonetici.ops.Outgoing(n, size, type) { cr.openInputStream(u) ?: throw java.io.IOException(n) }
        // Boyunu söylemeyen kaynak önce geçici olarak kopyalanır; karşı tarafa boy önceden bildirilmelidir.
        val f = File(File(app.cacheDir, "gonder").apply { mkdirs() }, System.nanoTime().toString()); cr.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        return com.armageddon.yonetici.ops.Outgoing(n, f.length(), type) { f.inputStream() }
    }

    // Yer seçme
    fun choosePlace(@StringRes title: Int, @StringRes bar: Int, sub: String, current: String, pick: (String) -> Unit) {
        dialog = Dialog.Place(title, volumes.map { v -> v.root + "/" + sub to (when (v.type) { VolumeType.INTERNAL -> str(R.string.internal_storage); VolumeType.SD -> str(R.string.sd_card); VolumeType.USB -> "USB" } + " › " + sub) }, current, pick).let { d ->
            d.copy(pick = { p -> if (p.isNotEmpty()) pick(p) else { clip = null; extractJob = null; placeJob = PlaceJob(bar) { x -> placeJob = null; stack.remove(Screen.Browser); pick(x) }; openFolder(internalRoot) } })
        }
    }
    /** "/storage/emulated/0/Download" yerine "Dahili Hafıza › Download". */
    fun placeName(p: String): String { val v = volumes.filter { p == it.root || p.startsWith(it.root + "/") }.maxByOrNull { it.root.length } ?: return p.substringAfterLast('/')
        return listOf(when (v.type) { VolumeType.INTERNAL -> str(R.string.internal_storage); VolumeType.SD -> str(R.string.sd_card); VolumeType.USB -> "USB" }).plus(p.removePrefix(v.root).split('/').filter { it.isNotEmpty() }).joinToString(" › ") }

    /** TV'deki sol menü: her seçimde yığın baştan kurulur. */
    fun tvGo(t: Tab, vararg s: Screen) {
        clearSelection()
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        tab = t
        s.forEach { stack.add(it) }
    }

    fun toVault(items: List<FileItem>) {
        clearSelection()
        pendingVault = items
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        tab = Tab.VAULT
    }
    fun confirmVault() {
        val list = files(pendingVault)
        pendingVault = emptyList()
        ops.run(R.string.op_encrypting, { _: Unit -> Msg(app.loc.resources.getQuantityString(R.plurals.vaulted, list.size, list.size)) }) { p -> vault.add(list, p) }
    }
    fun fromVault(items: List<VaultItem>) = ops.run(R.string.op_decrypting, { f: List<File> ->
        Msg(str(R.string.unvaulted, f.firstOrNull()?.parentFile?.name.orEmpty()))
    }) { p -> vault.export(items, File(internalRoot, "Download"), p) }

    fun openVaultItem(v: VaultItem) {
        if (v.kind !in listOf(Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT)) { dialog = Dialog.CannotOpen(v.name, null, v); return }
        ops.run(R.string.op_decrypting, { f: File ->
            if (vaultOpen) when (v.kind) {
                Kind.IMAGE -> open(Screen.Images(listOf(f.path), 0, true))
                Kind.VIDEO, Kind.AUDIO -> open(Screen.Player(listOf(f.path), 0, true))
                Kind.PDF -> open(Screen.Pdf(f.path, true))
                else -> open(Screen.Text(f.path, true))
            }
            null
        }) { p -> vault.openTemp(v, p) }
    }

    // Uygulama yedeği
    fun pickBackupDir(then: () -> Unit = {}) = choosePlace(R.string.backup_place, R.string.backup_here, str(R.string.backup_folder), prefs.value.backupDir) { p -> prefs.update { it.copy(backupDir = p) }; then() }
    fun backup(apps: List<AppInfo>) {
        val dir = File(prefs.value.backupDir)
        // Yer hiç seçilmediyse ya da USB çıkarıldıysa sorulur.
        if (apps.isEmpty() || ops.state.value?.title == R.string.op_backup) return
        if (dir.path.isEmpty() || !(dir.isDirectory || dir.parentFile?.isDirectory == true)) return pickBackupDir { backup(apps) }
        pickingApps = false; pickedApps.clear()
        ops.run(R.string.op_backup, { r: IntArray ->
            val res = app.loc.resources; val l = ArrayList<String>()
            if (r[0] > 0) l += res.getQuantityString(R.plurals.backed_up, r[0], r[0]); if (r[1] > 0) l += res.getQuantityString(R.plurals.backup_same, r[1], r[1]); if (r[2] > 0) l += res.getQuantityString(R.plurals.backup_bad, r[2], r[2])
            Msg(l.joinToString(". "), R.string.open_folder) { openFolder(dir.path) }
        }) { p ->
            val r = IntArray(3); p.total = apps.sumOf { it.apkSize }
            for (a in apps) try {
                val f = Backup.save(a, dir, p); r[if (f != null) 0 else 1]++
                p.check()
                if (f != null && prefs.value.backupLast) Backup.dropOlder(a, dir, f, p) { Backup.infoOf(app, it) }
            } catch (e: com.armageddon.yonetici.data.NoSpaceException) { throw e } catch (e: com.armageddon.yonetici.data.NeedUsbAccess) { throw e } catch (e: java.io.IOException) { r[2]++; if (apps.size == 1) throw e }
            r
        }
    }
    fun install(f: File) = ops.run(R.string.op_installing, { _: Unit -> null }) { p -> Backup.install(app, f, p) }

    /** Kurulum dosyasını önce uygulamanın kendi önbelleğine kopyalar, sonra paylaşır. */
    fun shareApk(app: AppInfo) = ops.run(R.string.op_copying, { out: File ->
        val uri = androidx.core.content.FileProvider.getUriForFile(this.app, this.app.packageName + ".files", out)
        val i = android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_STREAM, uri)
            .setType(if (out.name.endsWith(".apk")) "application/vnd.android.package-archive" else "application/octet-stream").addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { this.app.startActivity(android.content.Intent.createChooser(i, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { ops.say(str(R.string.no_app)) }
        null
    }) { p ->
        val dir = File(this@Vm.app.cacheDir, "apk").apply { deleteRecursively(); mkdirs() }
        p.total = app.apkSize
        Backup.save(app, dir, p)!!.also { p.touched.clear() }
    }

    /** Açılabilen türleri uygulama içinde gösterir; kalanlar için false döner. */
    fun view(item: FileItem, siblings: List<FileItem>): Boolean {
        if (item.isDir) { openFolder(item.path); return true }
        if (extOf(item.name) == "apk" || extOf(item.name) in Backup.bundleExt) { dialog = Dialog.Install(item.file); return true }
        if (hiddenByXiaomi(item.name)) { dialog = Dialog.CannotOpen(item.name, item.path, null); return true }
        val matching = siblings.filter { it.kind == item.kind }.map { it.path }.distinct()
        val same = if (item.path in matching) matching else listOf(item.path) + matching
        val i = same.indexOf(item.path).coerceAtLeast(0)
        when (item.kind) {
            Kind.IMAGE -> open(Screen.Images(same, i))
            Kind.VIDEO, Kind.AUDIO -> open(Screen.Player(same, i, fromCategory = screen is Screen.Files))
            Kind.PDF -> open(Screen.Pdf(item.path))
            Kind.TEXT -> open(Screen.Text(item.path))
            Kind.ZIP -> if (Archives.canOpen(item.name)) open(Screen.Arc(item.path)) else return false
            else -> return false
        }
        return true
    }
}
