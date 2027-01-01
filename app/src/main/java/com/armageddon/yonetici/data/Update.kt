package com.armageddon.yonetici.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.armageddon.yonetici.App
import com.armageddon.yonetici.BuildConfig
import com.armageddon.yonetici.MainActivity
import com.armageddon.yonetici.R
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class NotOurs : IOException("signature")

data class Release(val version: String, val url: String, val size: Long, val hash: String, val body: String, val testCode: Int = 0) {
    fun json(): JSONObject = JSONObject().put("v", version).put("u", url).put("s", size).put("h", hash).put("b", body).put("c", testCode)
    fun validTest(installedCode: Int): Boolean = testCode > installedCode &&
        Regex("""[0-9]+\.[0-9]+\.[0-9]+-test\.[0-9]+""").matches(version) &&
        url == "https://github.com/SamulVanunu/armageddon-yonetici/releases/download/test-$testCode-$version/Armageddon-Yonetici-TEST.apk" &&
        Regex("[a-fA-F0-9]{64}").matches(hash) && size in 1..(200L shl 20)
    /** Sürüm notu iki dildedir: "<!-- tr -->" ve "<!-- en -->" bölümleri. Yalnız madde satırları gösterilir. */
    fun notes(tr: Boolean): List<String> {
        val cut = Regex("<!--\\s*(tr|en)\\s*-->").findAll(body).toList(); val at = cut.indexOfFirst { it.groupValues[1] == if (tr) "tr" else "en" }
        val text = if (at < 0) body else body.substring(cut[at].range.last + 1, cut.getOrNull(at + 1)?.range?.first ?: body.length)
        return text.lineSequence().map { it.trim() }.filter { it.startsWith("- ") || it.startsWith("* ") }.map { it.drop(2).replace("**", "").trim() }.toList()
    }
    companion object {
        fun of(o: JSONObject) = Release(o.getString("v"), o.getString("u"), o.optLong("s"), o.optString("h"), o.optString("b"), o.optInt("c"))
        /** GitHub'ın "son sürüm" yanıtı. APK'sı olmayan ya da taslak sürüm sayılmaz. */
        fun github(o: JSONObject): Release? {
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
            val l = o.optJSONArray("assets") ?: return null
            val a = (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            return Release(o.optString("tag_name").trimStart('v', 'V'), a.getString("browser_download_url"), a.optLong("size"), a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:").orEmpty(), o.optString("body"))
        }
        /** TEST yalnız ayrı, numarası ve imzalı APK özeti belirli önsürümleri seçer. */
        fun testReleases(list: JSONArray, installedCode: Int): Release? {
            val entries = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { o ->
                if (o.optBoolean("draft") || !o.optBoolean("prerelease")) return@mapNotNull null
                val tag = o.optString("tag_name")
                val match = Regex("""test-([0-9]+)-([0-9]+\.[0-9]+\.[0-9]+-test\.[0-9]+)""").matchEntire(tag) ?: return@mapNotNull null
                val code = match.groupValues[1].toIntOrNull()?.takeIf { it > installedCode } ?: return@mapNotNull null
                val assets = o.optJSONArray("assets") ?: return@mapNotNull null
                val candidates = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }.filter { it.optString("name") == "Armageddon-Yonetici-TEST.apk" }
                val a = candidates.singleOrNull() ?: return@mapNotNull null
                val url = a.optString("browser_download_url")
                val expected = "https://github.com/SamulVanunu/armageddon-yonetici/releases/download/$tag/Armageddon-Yonetici-TEST.apk"
                val hash = a.optString("digest").removePrefix("sha256:")
                val size = a.optLong("size")
                if (url != expected || !Regex("[a-fA-F0-9]{64}").matches(hash) || !a.optString("digest").startsWith("sha256:") || size !in 1..(200L shl 20)) return@mapNotNull null
                Release(match.groupValues[2], url, size, hash, o.optString("body"), code)
            }
            val highest = entries.maxOfOrNull { it.testCode } ?: return null
            return entries.filter { it.testCode == highest }.singleOrNull()
        }
        fun newer(a: String, b: String): Boolean { val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }; for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }; return false }
    }
}

/** Yeni sürümü GitHub'dan öğrenir, indirir, imzasını denetler ve Android'in kurma ekranına verir. */
class Updater(private val app: App) {
    private val sp = app.getSharedPreferences("update", Context.MODE_PRIVATE)
    val latest = MutableStateFlow(sp.getString("r", null)?.let { runCatching { Release.of(JSONObject(it)) }.getOrNull() }?.takeIf { if (BuildConfig.TEST_CHANNEL) it.validTest(BuildConfig.VERSION_CODE) else Release.newer(it.version, BuildConfig.VERSION_NAME) })
    /** Yüzde; indirme yoksa -1. */
    val progress = MutableStateFlow(-1)
    var hidden: String? get() = sp.getString("hide", null); set(v) { sp.edit().putString("hide", v).apply() }
    /** Google Play'den kurulduysa güncellemeyi Play yapar; bu özellik hiç görünmez. */
    val allowed by lazy {
        val from = runCatching { if (Build.VERSION.SDK_INT >= 30) app.packageManager.getInstallSourceInfo(app.packageName).installingPackageName else @Suppress("DEPRECATION") app.packageManager.getInstallerPackageName(app.packageName) }.getOrNull()
        (BuildConfig.APPLICATION_ID == "com.armageddon.yonetici" || BuildConfig.TEST_CHANNEL && BuildConfig.APPLICATION_ID == "com.armageddon.yonetici.test") && from != "com.android.vending"
    }

    private fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000; setRequestProperty("User-Agent", "Armageddon-Yonetici"); if (responseCode != 200) { disconnect(); throw IOException("HTTP $responseCode") } }

    // TEST indirmeleri HTTPS ve GitHub'ın bilinen yayın dosyası sunucularıyla sınırlı.
    private fun openTest(raw: String): HttpURLConnection {
        var url = URL(raw)
        repeat(6) {
            if (url.protocol != "https" || url.userInfo != null || url.port !in listOf(-1, 443) ||
                url.host !in listOf("api.github.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")) throw IOException("update host")
            val c = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("User-Agent", "Armageddon-Yonetici-TEST")
            }
            val status = c.responseCode
            if (status == 200) return c
            val next = c.getHeaderField("Location")
            c.disconnect()
            if (status !in listOf(301, 302, 303, 307, 308) || next.isNullOrBlank()) throw IOException("HTTP $status")
            url = URL(url, next)
        }
        throw IOException("update redirects")
    }

    fun check(): Release? {
        if (!allowed) return null
        val c = if (BuildConfig.TEST_CHANNEL) openTest(BuildConfig.UPDATE_URL) else open(BuildConfig.UPDATE_URL)
        val raw = try { c.inputStream.use { it.upTo(2 shl 20) }.decodeToString() } finally { c.disconnect() }
        val r = if (BuildConfig.TEST_CHANNEL) Release.testReleases(JSONArray(raw), BuildConfig.VERSION_CODE)
            else Release.github(JSONObject(raw))?.takeIf { Release.newer(it.version, BuildConfig.VERSION_NAME) }
        sp.edit().putLong("at", System.currentTimeMillis()).putString("r", r?.json()?.toString()).apply()
        latest.value = r
        return r
    }
    /** Günde bir kez; yeni sürüm ilk görüldüğünde bildirim düşer. */
    fun daily() {
        if (!allowed || !app.prefs.value.updates || System.currentTimeMillis() - sp.getLong("at", 0) < 20 * 3_600_000L) return
        val r = runCatching { check() }.getOrNull() ?: return
        if (sp.getString("told", null) != r.version && !app.looksLikeTv) { sp.edit().putString("told", r.version).apply(); notify(r) }
    }
    private fun notify(r: Release) {
        val nm = app.getSystemService(NotificationManager::class.java); val l = app.loc
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("update", l.getString(R.string.updates), NotificationManager.IMPORTANCE_DEFAULT))
        val i = PendingIntent.getActivity(app, 5, Intent(app, MainActivity::class.java).setAction(MainActivity.UPDATE).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val first = r.notes(l.resources.configuration.locales[0].language == "tr").firstOrNull().orEmpty()
        runCatching { nm.notify(9, NotificationCompat.Builder(app, "update").setSmallIcon(R.drawable.ic_stat).setContentTitle(l.getString(R.string.update_ready, r.version)).setContentText(first).setAutoCancel(true).setContentIntent(i).build()) }
    }

    private fun file(r: Release) = File(File(app.cacheDir, "guncelleme").apply { mkdirs() }, "Armageddon-Yonetici-${r.version.filter { it.isDigit() || it == '.' }}.apk")
    /** İndirir ve doğrular. Android'in kurma ekranını açacak isteği verir. */
    @Synchronized fun fetch(r: Release): Intent {
        if (!allowed) throw IOException("update disabled")
        if (BuildConfig.TEST_CHANNEL && (r != latest.value || !r.validTest(BuildConfig.VERSION_CODE))) throw IOException("invalid test update")
        val f = file(r)
        try {
            progress.value = 0
            if (!f.isFile || !same(f, r)) {
                f.parentFile!!.listFiles()?.forEach { it.delete() }
                val tmp = File(f.path + ".part"); val c = if (BuildConfig.TEST_CHANNEL) openTest(r.url) else open(r.url); val n = c.contentLengthLong.takeIf { it > 0 } ?: r.size; var got = 0L
                try { c.inputStream.use { i -> tmp.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { val k = i.read(b); if (k < 0) break; got += k; if (got > 200L shl 20) throw IOException("too big"); o.write(b, 0, k); if (n > 0) progress.value = (got * 100 / n).toInt().coerceIn(0, 99) } } } } finally { c.disconnect() }
                if (!tmp.renameTo(f)) throw IOException("rename")
                if (!same(f, r)) { f.delete(); throw IOException("hash") }
            }
            progress.value = 100
            if (!ours(f, r)) { f.delete(); throw NotOurs() }
            return Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(app, app.packageName + ".files", f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        } finally { File(f.path + ".part").delete(); progress.value = -1 }
    }
    private fun same(f: File, r: Release): Boolean {
        if (BuildConfig.TEST_CHANNEL && (r.hash.length != 64 || r.size <= 0 || f.length() != r.size)) return false
        if (r.hash.length != 64) return r.size <= 0 || f.length() == r.size
        val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val k = i.read(b); if (k < 0) break; d.update(b, 0, k) } }
        return d.digest().joinToString("") { "%02x".format(it) }.equals(r.hash, true)
    }
    /** Dosya bu uygulamanın aynı anahtarla imzalanmış yeni sürümü mü. */
    private fun ours(f: File, r: Release): Boolean {
        val pm = app.packageManager; val fl = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val a = pm.getPackageArchiveInfo(f.path, fl) ?: return false; val b = pm.getPackageInfo(app.packageName, fl); val x = certs(a)
        return a.packageName == app.packageName && code(a) > code(b) && x.isNotEmpty() && x == certs(b) &&
            (!BuildConfig.TEST_CHANNEL || code(a) == r.testCode.toLong() && a.versionName == r.version)
    }
    @Suppress("DEPRECATION") private fun code(p: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
    @Suppress("DEPRECATION") private fun certs(p: PackageInfo) = (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures).orEmpty().map { it.toCharsString() }.toSet()

    fun schedule() { runCatching {
        val js = app.getSystemService(JobScheduler::class.java)
        if (!allowed || !app.prefs.value.updates) js.cancel(JOB)
        // Ağ koşulu ayrıca izin istediği için konmaz; bağlantı yoksa denetim sessizce atlanır.
        else if (js.allPendingJobs.none { it.id == JOB }) js.schedule(JobInfo.Builder(JOB, ComponentName(app, UpdateJob::class.java)).setPeriodic(86_400_000L).build())
    } }
    private companion object { const val JOB = 31 }
}
class UpdateJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { Thread { runCatching { (application as App).updater.daily() }; jobFinished(p, false) }.start(); return true }
    override fun onStopJob(p: JobParameters) = false
}
