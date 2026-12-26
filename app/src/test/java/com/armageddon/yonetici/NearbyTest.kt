package com.armageddon.yonetici

import com.armageddon.yonetici.data.*
import com.armageddon.yonetici.ops.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Gerçek soketlerle: iki motor birbirine gönderir. Resmî LocalSend komut satırı varsa onunla da denenir. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class NearbyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val open = ArrayList<Nearby>()
    private class Host(override val name: String, val dir: File, val trust: MutableSet<String> = HashSet()) : NearbyHost {
        override val model = "Test"; override val type = "mobile"
        override fun dest() = dir
        override fun trusted(id: String) = id in trust
    }
    private val ids = HashMap<String, Identity>()
    private fun id(n: String) = ids.getOrPut(n) { Identity.load(File(tmp.root, "kimlik-$n")) }
    private fun near(n: String, dir: File, port: Int, trust: MutableSet<String> = HashSet()) = Nearby(Host(n, dir, trust), { id(n) }, port).also { open += it; it.hold("test") }
    private fun until(s: Long = 20, f: () -> Boolean) { val e = System.nanoTime() + s * 1_000_000_000; while (!f()) { if (System.nanoTime() > e) fail("süre doldu"); Thread.sleep(30) } }
    private fun f(d: File, n: String, b: ByteArray) = File(d, n).apply { parentFile!!.mkdirs(); writeBytes(b) }
    private fun Nearby.last(id: Int) = jobs.value.first { it.id == id }
    private val big = ByteArray(3_000_001) { (it % 251).toByte() }
    @After fun close() = open.forEach { it.release("test") }

    private fun two(trust: Boolean = false): Triple<Nearby, Nearby, File> {
        val dst = tmp.newFolder("alan"); val b = near("TV", dst, 41317, if (trust) hashSetOf(id("Telefon").fingerprint) else HashSet()); val a = near("Telefon", tmp.newFolder(), 42317)
        assertTrue(a.find("127.0.0.1:41317")); return Triple(a, b, dst)
    }

    @Test fun identityStaysTheSame() { val d = tmp.newFolder(); val a = Identity.load(d); assertEquals(a.fingerprint, Identity.load(d).fingerprint); assertEquals(64, a.fingerprint.length); a.cert.verify(a.cert.publicKey) }
    @Test fun findsAndSendsFoldersAfterYes() {
        val (a, b, dst) = two(); val src = tmp.newFolder(); f(dst, "Köy evi.mp4", "eski".toByteArray()); f(dst, "Klasör/eski.txt", "x".toByteArray())
        val v = f(src, "Köy evi.mp4", big); v.setLastModified(1_700_000_000_000); f(src, "Klasör/alt/ş.txt", "1".toByteArray()); f(src, "Klasör/boş.bin", ByteArray(0))
        assertEquals("TV", a.peers.value.single().name)
        val n = a.send(a.peers.value.single(), Nearby.of(listOf(v, File(src, "Klasör"))))
        until { b.ask.value != null }; val q = b.ask.value!!
        assertEquals("Telefon", q.peer.name); assertTrue(q.known); assertEquals(3, q.files.size); assertEquals(3_000_002, q.total)
        assertTrue("onaydan önce hiçbir şey inmez", dst.walk().filter { it.isFile }.count() == 2)
        b.reply(q, true); until { !a.last(n).step.live && b.jobs.value.none { it.step.live } }
        assertEquals(Step.DONE, a.last(n).step); assertEquals(Step.DONE, b.jobs.value.single().step); assertEquals(3, b.jobs.value.single().paths.size)
        assertEquals("eski", File(dst, "Köy evi.mp4").readText()); assertArrayEquals(big, File(dst, "Köy evi (1).mp4").readBytes()); assertEquals(1_700_000_000_000, File(dst, "Köy evi (1).mp4").lastModified())
        assertEquals("1", File(dst, "Klasör (1)/alt/ş.txt").readText()); assertEquals(0, File(dst, "Klasör (1)/boş.bin").length()); assertEquals(listOf("eski.txt"), File(dst, "Klasör").list()!!.toList())
        assertTrue(dst.walk().none { it.name.endsWith(".part") })
    }
    @Test fun noMeansNothingArrives() {
        val (a, b, dst) = two(); val n = a.send(a.peers.value.single(), Nearby.of(listOf(f(tmp.newFolder(), "x", big)))); until { b.ask.value != null }
        b.reply(b.ask.value!!, false); until { !a.last(n).step.live }; assertEquals(Step.REFUSED, a.last(n).step); assertEquals(0, dst.list()!!.size); assertTrue(b.jobs.value.isEmpty())
    }
    @Test fun trustedDeviceIsNotAsked() {
        val (a, b, dst) = two(true); val n = a.send(a.peers.value.single(), Nearby.of(listOf(f(tmp.newFolder(), "x.bin", big)))); until { !a.last(n).step.live }
        assertEquals(Step.DONE, a.last(n).step); assertNull(b.ask.value); assertArrayEquals(big, File(dst, "x.bin").readBytes())
    }
    @Test fun cancelBeforeAnswerAndDuringTransfer() {
        val (a, b, dst) = two(); val p = a.peers.value.single(); val n = a.send(p, Nearby.of(listOf(f(tmp.newFolder(), "x", big)))); until { b.ask.value != null }
        a.cancel(n); until { b.ask.value == null && !a.last(n).step.live }; assertEquals(Step.CANCELLED, a.last(n).step)
        // Geç gelen iptal haberi sonraki isteği düşürmemeli.
        repeat(15) { val k = a.send(p, Nearby.of(listOf(f(tmp.newFolder(), "x", big)))); until { b.ask.value != null }; a.cancel(k); until { b.ask.value == null && !a.last(k).step.live }; assertEquals(Step.CANCELLED, a.last(k).step) }
        val slow = Outgoing("yavas.bin", 50_000_000, "application/octet-stream") { object : java.io.InputStream() { override fun read() = 1; override fun read(x: ByteArray, o: Int, l: Int): Int { Thread.sleep(20); return minOf(l, 20_000) } } }
        for (sender in listOf(true, false)) {
            val k = a.send(p, listOf(slow)); until { b.ask.value != null }; b.reply(b.ask.value!!, true); until { b.jobs.value.firstOrNull { it.step.live }.let { it != null && it.done > 0 } }
            if (sender) a.cancel(k) else b.cancel(b.jobs.value.first().id)
            until { !a.last(k).step.live && !b.jobs.value.first().step.live }; assertEquals("gönderen $sender", Step.CANCELLED, b.jobs.value.first().step); assertEquals("gönderen $sender", Step.CANCELLED, a.last(k).step)
            until { dst.list()!!.isEmpty() }
        }
    }
    @Test fun wrongDeviceGetsNothing() {
        val (a, b, _) = two(); val n = a.send(a.peers.value.single().copy(id = "00".repeat(32)), Nearby.of(listOf(f(tmp.newFolder(), "x", big))))
        until { !a.last(n).step.live }; assertEquals(Step.FAILED, a.last(n).step); assertNull(b.ask.value)
    }
    @Test fun strangersCannotUploadOrPretend() {
        val (a, b, dst) = two(); val ssl = id("Telefon").ssl
        assertEquals(403, httpCall("127.0.0.1", 41317, ssl, "POST", "${Nearby.API}/upload?sessionId=x&fileId=f0&token=y", length = 1, write = { it.write(1) }).code)
        val fake = """{"info":{"alias":"Sahte","version":"2.0","fingerprint":"${"AB".repeat(32)}","port":1,"protocol":"https"},"files":{"a":{"id":"a","fileName":"a","size":1,"fileType":"x"}}}"""
        assertEquals(403, httpCall("127.0.0.1", 41317, ssl, "POST", "${Nearby.API}/prepare-upload", fake.toByteArray()).code); assertNull(b.ask.value)
        httpCall("127.0.0.1", 41317, ssl, "POST", "${Nearby.API}/register", """{"alias":"Sahte","fingerprint":"${"AB".repeat(32)}","port":1}""".toByteArray()); assertTrue(b.peers.value.none { it.name == "Sahte" })
        assertEquals(0, dst.list()!!.size); assertEquals(1, a.peers.value.size)
    }
    @Test fun textIsShownNotSaved() {
        val (a, b, dst) = two(); val n = a.send(a.peers.value.single(), listOf(Nearby.text("https://ornek.com ığüşöç"))); until { !a.last(n).step.live }
        assertEquals(Step.DONE, a.last(n).step); assertEquals("https://ornek.com ığüşöç", b.ask.value!!.text); assertEquals(0, dst.list()!!.size)
    }
    @Test fun namesCannotEscape() {
        assertEquals(listOf("a.txt"), Nearby.safePath("../../a.txt")); assertEquals(listOf("etc", "x"), Nearby.safePath("/etc/./x")); assertEquals(listOf("c_", "b", "gizli"), Nearby.safePath("c:\\b\\.gizli")); assertEquals(listOf("dosya"), Nearby.safePath("///.."))
        val uzun = Nearby.safePath("ş".repeat(300) + ".mp4").single(); assertTrue(uzun.endsWith(".mp4") && uzun.toByteArray().size <= 200)
    }
    @Test fun browserLink() {
        val src = tmp.newFolder(); val l = LinkShare(Nearby.of(listOf(f(src, "Köy \"evi\" <b>.mp4", big), f(src, "not.txt", "merhaba".toByteArray()))), "Telefon"); val u = l.url("127.0.0.1")
        fun get(x: String, r: String? = null) = (URL(x).openConnection() as HttpURLConnection).apply { setRequestProperty("Accept-Language", "tr-TR"); if (r != null) setRequestProperty("Range", r) }
        try {
            val h = get(u).inputStream.readBytes().decodeToString(); assertTrue(h.contains("&lt;b&gt;.mp4") && h.contains("Hepsini ZIP") && !h.contains("<b>.mp4"))
            assertArrayEquals(big, get("$u/0").inputStream.readBytes()); val r = get("$u/0", "bytes=3000000-"); assertEquals(206, r.responseCode); assertEquals(1, r.inputStream.readBytes().size); until { l.taken.value == 2 }
            val z = java.util.zip.ZipInputStream(get("$u/hepsi.zip").inputStream); assertArrayEquals(big, z.run { nextEntry; readBytes() }); assertEquals("merhaba", z.run { nextEntry; readBytes().decodeToString() })
            assertEquals(404, get(u.dropLast(3) + "/0").responseCode); assertEquals(404, get(u.substringBeforeLast('/')).responseCode); assertEquals(416, get("$u/1", "bytes=99-").responseCode)
        } finally { l.stop() }
    }

    // ---- Tarayıcıdan alma
    private fun web(n: String, dst: File, f: (Nearby, com.armageddon.yonetici.ops.WebDrop) -> Unit) { val b = Nearby(Host(n, dst), { id(n) }, 41317).also { open += it }; val w = com.armageddon.yonetici.ops.WebDrop(b, "Salon TV", listOf(48080)); w.start(); try { f(b, w) } finally { w.stop() } }
    private fun post(w: com.armageddon.yonetici.ops.WebDrop, path: String, body: ByteArray = ByteArray(0)) = httpCall("127.0.0.1", w.port.value, null, "POST", path, body, readMs = 20_000)
    private fun key(w: com.armageddon.yonetici.ops.WebDrop) = w.url("x").substringAfterLast('/')
    private fun askFor(vararg f: Pair<String, Int>) = org.json.JSONObject().put("files", org.json.JSONObject().apply { f.forEachIndexed { i, (n, z) -> put("f$i", org.json.JSONObject().put("name", n).put("size", z).put("type", "video/mp4").put("time", 1_700_000_000_000)) } }).toString().toByteArray()

    @Test fun browserNeedsKeyOrCode() = web("TV", tmp.newFolder("alan")) { b, w ->
        fun get(p: String) = httpCall("127.0.0.1", w.port.value, null, "GET", p).let { it.code to String(it.body) }
        val k = key(w); assertTrue(get("/$k").second.contains(k)); assertEquals(404, get("/yanlis").first); assertFalse("kod sayfası anahtarı ele vermez", get("/").second.contains(k)); assertEquals(404, post(w, "/yanlis/sor", askFor("a" to 1)).code)
        val good = w.code.value; val bad = if (good == "0000") "0001" else "0000"
        assertEquals("code", org.json.JSONObject(String(post(w, "/kod", bad.toByteArray()).body)).getString("error"))
        assertEquals(k, org.json.JSONObject(String(post(w, "/kod", good.toByteArray()).body)).getString("key"))
        repeat(5) { post(w, "/kod", bad.toByteArray()) }; if (w.code.value == good) repeat(5) { post(w, "/kod", bad.toByteArray()) }
        assertNotEquals("çok yanlış denemede kod değişir", good, w.code.value); assertNull(b.ask.value)
    }
    @Test fun browserSendsAfterYes() { val dst = tmp.newFolder("alan"); web("TV", dst) { b, w ->
        val k = key(w); f(dst, "Köy evi.mp4", "eski".toByteArray())
        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        // Yanıt gecikince arada boşluk gelir; JSON yine okunur.
        val r = pool.submit<String> { String(post(w, "/$k/sor", askFor("Köy evi.mp4" to big.size, "../../gizli/ş.txt" to 1)).body) }
        until { b.ask.value != null }; val q = b.ask.value!!; assertTrue(q.web); assertFalse(q.known); assertEquals(2, q.files.size); assertEquals(1, dst.walk().count { it.isFile })
        Thread.sleep(6500); q.stay = true; b.reply(q, true); val raw = r.get(); assertTrue(raw.startsWith(" ")); val o = org.json.JSONObject(raw); val sid = o.getString("sessionId"); val t = o.getJSONObject("files")
        assertEquals(403, post(w, "/$k/yukle?sessionId=$sid&fileId=f0&token=x", big).code)
        assertEquals(200, post(w, "/$k/yukle?sessionId=$sid&fileId=f0&token=${t.getString("f0")}", big).code); assertEquals(200, post(w, "/$k/yukle?sessionId=$sid&fileId=f1&token=${t.getString("f1")}", "1".toByteArray()).code)
        until { b.jobs.value.single().step == Step.DONE }; assertArrayEquals(big, File(dst, "Köy evi (1).mp4").readBytes()); assertEquals("eski", File(dst, "Köy evi.mp4").readText()); assertTrue(dst.walk().filter { it.isFile }.all { it.canonicalPath.startsWith(dst.canonicalPath) }); assertEquals(3, dst.walk().count { it.isFile })
        // "Bu ekran kapanana kadar sorma" seçilmişti: ikinci istek sorulmadan açılır.
        assertTrue(org.json.JSONObject(String(post(w, "/$k/sor", askFor("b.mp4" to 3)).body)).has("sessionId")); assertNull(b.ask.value)
        b.cancel(b.jobs.value.first().id); until { b.jobs.value.none { it.step.live } }; assertEquals(Step.CANCELLED, b.jobs.value.first().step)
    } }
    @Test fun browserIsRefusedAndClosed() { val dst = tmp.newFolder("alan"); web("TV", dst) { b, w ->
        val k = key(w); val pool = java.util.concurrent.Executors.newCachedThreadPool(); val r = pool.submit<String> { String(post(w, "/$k/sor", askFor("a.mp4" to 9)).body) }
        until { b.ask.value != null }; b.reply(b.ask.value!!, false); assertEquals("rejected", org.json.JSONObject(r.get()).getString("error")); assertEquals(0, dst.list()!!.size); assertTrue(b.jobs.value.isEmpty())
        val p = w.port.value; w.stop(); until { runCatching { httpCall("127.0.0.1", p, null, "GET", "/$k") }.isFailure }; w.start(); assertEquals("geri dönünce aynı karekod geçer", k, key(w)); assertEquals(200, httpCall("127.0.0.1", w.port.value, null, "GET", "/$k").code)
    } }
    @Test fun browserNames() { val n = com.armageddon.yonetici.ops.WebDrop.Companion::browserName; assertEquals("iPhone", n("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X)")); assertEquals("Windows", n("Mozilla/5.0 (Windows NT 10.0)")); assertNull(n("x")) }

    // ---- Resmî LocalSend ile (LOCALSEND=komutun yolu)
    private val cli = System.getenv("LOCALSEND").orEmpty()
    private fun run(vararg a: String, dest: File): Process = ProcessBuilder(cli, *a).directory(tmp.root).redirectErrorStream(true).redirectOutput(File("/tmp/ls/${dest.name}.log")).apply { environment()["XDG_CONFIG_HOME"] = File(tmp.root, "ls-${dest.name}").path }.start()
    @Test fun realLocalSendSendsToUs() {
        assumeTrue(cli.isNotEmpty()); val dst = tmp.newFolder("bizde"); val b = near("Armageddon Test", dst, Nearby.PORT); val src = tmp.newFolder(); val v = f(src, "Köy evi.mp4", big); f(src, "Klasör/alt/ş.txt", "1".toByteArray())
        val p = run("--alias", "Gercek", "--port", "53400", "send", "--to", "Armageddon Test", v.path, File(src, "Klasör").path, dest = File("gonder"))
        until(30) { b.ask.value != null }; assertEquals("Gercek", b.ask.value!!.peer.name); assertTrue(b.ask.value!!.known); b.reply(b.ask.value!!, true)
        assertTrue(p.waitFor(30, TimeUnit.SECONDS)); assertEquals(File("/tmp/ls/gonder.log").readText(), 0, p.exitValue()); until { b.jobs.value.single().step == Step.DONE }
        assertArrayEquals(big, File(dst, "Köy evi.mp4").readBytes()); assertEquals("1", File(dst, "Klasör/alt/ş.txt").readText())
        run("--alias", "Gercek", "--port", "53400", "send", "--to", "Armageddon Test", "--text", "selam ığ", dest = File("yazi")).waitFor(30, TimeUnit.SECONDS); assertEquals("selam ığ", b.ask.value!!.text)
    }
    /** Karşıda resmî LocalSend alıcı olarak açık olmalı (adı "Alici", kapı 53500, klasör LOCALSEND_ALAN). */
    @Test fun realLocalSendReceivesFromUs() {
        val at = System.getenv("LOCALSEND_ALAN").orEmpty(); assumeTrue(at.isNotEmpty()); val a = near("Armageddon Test", tmp.newFolder(), 53317); val src = tmp.newFolder(); val v = f(src, "Köy evi.mp4", big); f(src, "Klasör/alt/ş.txt", "1".toByteArray())
        a.hold("ekran"); until(30) { a.peers.value.any { it.name == "Alici" } }; val p = a.peers.value.first { it.name == "Alici" }; assertEquals(53500, p.port); assertTrue(p.https)
        val n = a.send(p, Nearby.of(listOf(v, File(src, "Klasör")))); until(40) { !a.last(n).step.live }; assertEquals(Step.DONE, a.last(n).step); a.release("ekran")
        until { File(at, "Köy evi.mp4").length() == big.size.toLong() }; assertArrayEquals(big, File(at, "Köy evi.mp4").readBytes()); assertTrue(File(at).walk().any { it.name == "ş.txt" && it.readText() == "1" })
    }
}
