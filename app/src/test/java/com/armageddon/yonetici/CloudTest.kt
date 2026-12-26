package com.armageddon.yonetici

import android.content.Context
import android.net.Uri
import org.robolectric.RuntimeEnvironment
import com.armageddon.yonetici.data.*
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream
import java.net.URLDecoder

/** Hizmetlerin belgelerindeki kurallara göre davranan küçük bir bulut. Kopan bağlantı ve süresi dolan anahtar da oynatılır. */
private class Fake(val kind: Protocol) : Dispatcher() {
    class Node(val id: String, var name: String, val parent: String, val dir: Boolean, var bytes: ByteArray = ByteArray(0))
    val nodes = LinkedHashMap<String, Node>(); var token = "t1"; var refresh = "r1"; var refreshed = 0; var cut = 0; var serverErrors = 0; var full = false
    val seen = ArrayList<String>(); private var n = 0; private val sessions = HashMap<String, Triple<Buffer, String, String>>()
    lateinit var base: HttpUrl
    val root = if (kind == Protocol.BOX) "0" else "root"
    init { nodes[root] = Node(root, "", "", true) }
    fun put(name: String, parent: String, dir: Boolean, b: ByteArray = ByteArray(0)) = Node("i${++n}", name, parent, dir, b).also { nodes[it.id] = it }
    fun kids(id: String) = nodes.values.filter { it.parent == id }
    fun at(path: String): Node? { var c = nodes[root]!!; path.split('/').filter { it.isNotEmpty() }.forEach { s -> c = kids(c.id).firstOrNull { it.name == s } ?: return null }; return c }
    private fun kill(id: String) { kids(id).forEach { kill(it.id) }; nodes.remove(id) }
    private fun ok(o: JSONObject, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(o.toString())
    private fun bad(code: Int, t: String) = MockResponse().setResponseCode(code).setBody(t)
    private fun file(r: RecordedRequest, b: ByteArray): MockResponse {
        val from = r.getHeader("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0; val part = b.copyOfRange(from, b.size)
        val m = MockResponse().setResponseCode(if (from > 0) 206 else 200).setBody(Buffer().write(part))
        if (cut > 0 && part.size > 1000) { cut--; m.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) }
        return m
    }

    @Synchronized override fun dispatch(r: RecordedRequest): MockResponse = try { go(r) } catch (t: Throwable) { t.printStackTrace(); bad(599, t.toString()) }
    private fun go(r: RecordedRequest): MockResponse {
        val u = r.requestUrl!!; val p = u.encodedPath; seen += "${r.method} $p"
        if (p.endsWith("/token")) {
            val f = r.body.readUtf8().split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            if (f["grant_type"] == "authorization_code") { if (f["code"] != "kod1" || f["redirect_uri"] != Clouds.BACK) return bad(400, "{\"error\":\"invalid_grant\"}"); if (kind == Protocol.BOX) assertEquals("gizli", f["client_secret"]) else assertTrue(f["code_verifier"]!!.length >= 43) }
            else if (f["grant_type"] == "refresh_token") { if (f["refresh_token"] != refresh) return bad(400, "{\"error\":\"invalid_grant\"}"); refreshed++; token = "t${refreshed + 1}"; if (kind != Protocol.DROPBOX) refresh = "r${refreshed + 1}" }
            return ok(JSONObject().put("access_token", token).put("expires_in", 3600).apply { if (kind != Protocol.DROPBOX || f["grant_type"] == "authorization_code") put("refresh_token", refresh) })
        }
        val free = p.startsWith("/oturum/") && kind == Protocol.ONEDRIVE
        if (free) assertNull("yükleme adresine anahtar yollanmaz", r.getHeader("Authorization")) else if (r.getHeader("Authorization") != "Bearer $token") return bad(401, "{}")
        if (serverErrors > 0) { serverErrors--; return bad(503, "") }
        if (full && r.method != "GET" && ("upload" in p || "content" in p || p.contains("/oturum") || p.contains("UploadSession"))) return bad(if (kind == Protocol.ONEDRIVE) 507 else if (kind == Protocol.DROPBOX) 409 else 403, "{\"error_summary\":\"path/insufficient_space/.\",\"error\":{\"errors\":[{\"reason\":\"storageQuotaExceeded\"}]},\"code\":\"storage_limit_exceeded\"}")
        return when (kind) { Protocol.GDRIVE -> drive(r, u); Protocol.DROPBOX -> dropbox(r, u); Protocol.ONEDRIVE -> one(r, u); else -> box(r, u) }
    }
    /** Parçalı yükleme: "bytes a-b/toplam". Bağlantı kesilecekse yarısı alınmış sayılır. */
    private fun piece(r: RecordedRequest, id: String, done: (ByteArray) -> MockResponse, more: (Long) -> MockResponse): MockResponse {
        val s = sessions[id]!!.first; val h = r.getHeader("Content-Range")!!.removePrefix("bytes "); val total = h.substringAfter('/').toLong()
        if (h.startsWith("*")) return if (s.size == total) done(s.snapshot().toByteArray()) else more(s.size)
        val a = h.substringBefore('-').toLong(); assertEquals("parça sırası", s.size, a); val b = r.body.readByteArray(); assertEquals(h.substringAfter('-').substringBefore('/').toLong() - a + 1, b.size.toLong())
        if (cut > 0) { cut--; s.write(b, 0, b.size / 2); return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }
        s.write(b); return if (s.size == total) done(s.snapshot().toByteArray()) else { assertEquals(0, b.size % (256 * 1024)); assertEquals(0, b.size % (320 * 1024)); more(s.size) }
    }

    private fun drive(r: RecordedRequest, u: HttpUrl): MockResponse {
        val s = u.pathSegments; fun f(x: Node) = JSONObject().put("id", x.id).put("name", x.name).put("mimeType", if (x.dir) "application/vnd.google-apps.folder" else "video/mp4").put("size", "${x.bytes.size}").put("modifiedTime", "2026-12-01T10:00:00.000Z")
        fun q(x: String) = x.replace("\\'", "'")
        return when {
            s[0] == "oturum" -> piece(r, s[1], { b -> val (_, name, par) = sessions[s[1]]!!; val x = kids(par).firstOrNull { it.name == name && it.bytes.contentEquals(b) && b.isNotEmpty() } ?: put(name, par, false, b); ok(f(x)) }) { at -> MockResponse().setResponseCode(308).apply { if (at > 0) setHeader("Range", "bytes=0-${at - 1}") } }
            s[0] == "upload" -> { val o = JSONObject(r.body.readUtf8()); val id = "s${++n}"; sessions[id] = Triple(Buffer(), o.getString("name"), o.getJSONArray("parents").getString(0)); if (r.getHeader("X-Upload-Content-Length") == "0") sessions[id + "b"] = sessions[id]!!; MockResponse().setHeader("Location", base.resolve("/oturum/$id").toString()) }
            r.method == "GET" && s.size == 3 -> {
                val query = u.queryParameter("q")!!; assertTrue("trashed = false" in query)
                val l = if (query.startsWith("name")) kids("root").filter { it.name == "Armageddon" && it.dir } else { val id = query.substringAfter('\'').substringBefore('\''); if (nodes[id] == null) return bad(404, "{}"); kids(id) }
                val at = u.queryParameter("pageToken")?.toInt() ?: 0; val page = l.drop(at).take(3)
                ok(JSONObject().put("files", JSONArray(page.map(::f))).apply { if (at + 3 < l.size) put("nextPageToken", "${at + 3}") })
            }
            r.method == "POST" -> { val o = JSONObject(r.body.readUtf8()); ok(f(put(q(o.getString("name")), o.optJSONArray("parents")?.getString(0) ?: "root", "folder" in o.getString("mimeType")))) }
            r.method == "PATCH" -> { assertTrue(JSONObject(r.body.readUtf8()).getBoolean("trashed")); if (nodes[s[3]] == null) bad(404, "{}") else { kill(s[3]); ok(JSONObject()) } }
            r.method == "GET" -> { assertEquals("media", u.queryParameter("alt")); nodes[s[3]]?.let { file(r, it.bytes) } ?: bad(404, "{}") }
            else -> bad(400, "?")
        }
    }
    private fun dropbox(r: RecordedRequest, u: HttpUrl): MockResponse {
        val what = u.encodedPath.removePrefix("/2/"); val raw = r.getHeader("Dropbox-API-Arg"); raw?.let { a -> assertTrue(a.all { it.code in 32..126 }) }
        val o = if (raw != null) JSONObject(raw) else JSONObject(r.body.readUtf8().ifEmpty { "{}" }); val path = o.optString("path"); val missing = bad(409, "{\"error_summary\":\"path/not_found/..\"}")
        fun parent(p: String) = at(p.substringBeforeLast('/'))!!.id
        fun entry(x: Node) = JSONObject().put(".tag", if (x.dir) "folder" else "file").put("name", x.name).put("size", x.bytes.size).put("client_modified", "2026-12-01T10:00:00Z")
        fun commit(p: String, b: ByteArray): MockResponse { assertTrue(o.toString().contains("\"add\"")); put(p.substringAfterLast('/'), parent(p), false, b); return ok(JSONObject()) }
        return when (what) {
            "files/list_folder" -> { assertNotEquals("/", path); val l = kids((at(path) ?: return missing).id); ok(JSONObject().put("entries", JSONArray(l.take(2).map(::entry))).put("cursor", "$path|2").put("has_more", l.size > 2)) }
            "files/list_folder/continue" -> { val (p, k) = o.getString("cursor").split('|'); val l = kids(at(p)!!.id).drop(k.toInt()); ok(JSONObject().put("entries", JSONArray(l.map(::entry))).put("cursor", "").put("has_more", false)) }
            "files/download" -> file(r, (at(path) ?: return missing).bytes)
            "files/upload" -> commit(path, r.body.readByteArray())
            "files/upload_session/start" -> { val id = "s${++n}"; sessions[id] = Triple(Buffer(), "", ""); ok(JSONObject().put("session_id", id)) }
            "files/upload_session/append_v2" -> { val c = o.getJSONObject("cursor"); val s = sessions[c.getString("session_id")]!!.first; val b = r.body.readByteArray(); if (c.getLong("offset") != s.size) return bad(409, "{\"error_summary\":\"incorrect_offset/.\",\"error\":{\".tag\":\"incorrect_offset\",\"correct_offset\": ${s.size}}}"); s.write(b)
                if (cut > 0) { cut--; MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) } else ok(JSONObject()) }
            "files/upload_session/finish" -> { val c = o.getJSONObject("cursor"); val s = sessions[c.getString("session_id")]!!.first; assertEquals(s.size, c.getLong("offset")); commit(o.getJSONObject("commit").getString("path"), s.readByteArray()) }
            "files/create_folder_v2" -> { put(path.substringAfterLast('/'), parent(path), true); ok(JSONObject()) }
            "files/delete_v2" -> { kill((at(path) ?: return missing).id); ok(JSONObject()) }
            "users/get_current_account" -> { assertNull(r.getHeader("Content-Type")); ok(JSONObject().put("email", "ayse@example.com")) }
            else -> bad(400, "?")
        }
    }
    private fun one(r: RecordedRequest, u: HttpUrl): MockResponse {
        if (u.pathSegments[0] == "indir") return file(r, nodes[u.pathSegments[1]]!!.bytes)
        if (u.pathSegments[0] == "oturum") { val id = u.pathSegments[1]; if (r.method == "GET") return ok(JSONObject().put("nextExpectedRanges", JSONArray().put("${sessions[id]!!.first.size}-")))
            return piece(r, id, { b -> val (_, name, par) = sessions[id]!!; put(name, par, false, b); ok(JSONObject().put("id", "x"), 201) }) { at -> ok(JSONObject().put("nextExpectedRanges", JSONArray().put("$at-")), 202) } }
        val rest = u.encodedPath.removePrefix("/v1.0/me"); if (rest.isEmpty()) return ok(JSONObject().put("mail", JSONObject.NULL).put("userPrincipalName", "ali@example.com"))
        val t = rest.removePrefix("/drive/root"); val path = if (t.startsWith(":/")) URLDecoder.decode(t.removePrefix(":").substringBefore(':'), "UTF-8") else "/"; val tail = if (t.startsWith(":/")) t.removePrefix(":").substringAfter(":/", "") else t.removePrefix("/")
        val x = at(path); fun par() = at(path.substringBeforeLast('/'))!!.id
        return when {
            tail == "children" && r.method == "GET" -> { val l = kids((x ?: return bad(404, "{}")).id); val k = u.queryParameter("k")?.toInt() ?: 0
                ok(JSONObject().put("value", JSONArray(l.drop(k).take(2).map { JSONObject().put("name", it.name).put("size", it.bytes.size).put("lastModifiedDateTime", "2026-12-01T10:00:00Z").put(if (it.dir) "folder" else "file", JSONObject()) })).apply { if (l.size > k + 2) put("@odata.nextLink", base.resolve(u.encodedPath + "?k=${k + 2}").toString()) }) }
            tail == "children" -> { put(JSONObject(r.body.readUtf8()).getString("name"), x!!.id, true); ok(JSONObject(), 201) }
            tail == "content" && r.method == "GET" -> if (x == null) bad(404, "{}") else MockResponse().setResponseCode(302).setHeader("Location", base.resolve("/indir/${x.id}").toString())
            tail == "content" -> { put(path.substringAfterLast('/'), par(), false, r.body.readByteArray()); ok(JSONObject(), 201) }
            tail == "createUploadSession" -> { val id = "s${++n}"; sessions[id] = Triple(Buffer(), path.substringAfterLast('/'), par()); ok(JSONObject().put("uploadUrl", base.resolve("/oturum/$id").toString())) }
            tail == "" && r.method == "DELETE" -> if (x == null) bad(404, "{}") else { kill(x.id); MockResponse().setResponseCode(204) }
            else -> bad(400, "? $rest")
        }
    }
    private fun box(r: RecordedRequest, u: HttpUrl): MockResponse {
        val s = u.pathSegments.dropWhile { it != "2.0" }.drop(1)
        return when {
            s == listOf("users", "me") -> ok(JSONObject().put("login", "can@example.com"))
            s.getOrNull(2) == "items" -> { if (nodes[s[1]] == null) return bad(404, "{}"); val l = kids(s[1]); val at = u.queryParameter("offset")!!.toInt()
                ok(JSONObject().put("total_count", l.size).put("entries", JSONArray(l.drop(at).take(2).map { JSONObject().put("type", if (it.dir) "folder" else "file").put("id", it.id).put("name", it.name).put("size", it.bytes.size).put("modified_at", "2026-12-01T02:00:00-08:00") }))) }
            r.method == "OPTIONS" -> ok(JSONObject())
            s == listOf("files", "content") -> { val b = r.body.readByteArray(); val t = String(b, Charsets.ISO_8859_1); val sep = "--" + r.getHeader("Content-Type")!!.substringAfter("boundary="); val parts = t.split(sep).drop(1).dropLast(1).map { it.substringAfter("\r\n\r\n").removeSuffix("\r\n") }; assertTrue(t.indexOf("attributes") < t.indexOf("name=\"file\""))
                val a = JSONObject(String(parts[0].toByteArray(Charsets.ISO_8859_1))); val x = put(a.getString("name"), a.getJSONObject("parent").getString("id"), false, parts[1].toByteArray(Charsets.ISO_8859_1)); ok(JSONObject().put("entries", JSONArray().put(JSONObject().put("id", x.id))), 201) }
            s.getOrNull(2) == "content" -> nodes[s[1]]?.let { file(r, it.bytes) } ?: bad(404, "{}")
            r.method == "POST" -> { val o = JSONObject(r.body.readUtf8()); ok(JSONObject().put("id", put(o.getString("name"), o.getJSONObject("parent").getString("id"), true).id), 201) }
            r.method == "DELETE" -> { if (nodes[s[1]] == null) return bad(404, "{}"); if (s[0] == "folders") assertEquals("true", u.queryParameter("recursive")); kill(s[1]); MockResponse().setResponseCode(204) }
            else -> bad(400, "?")
        }
    }
}

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
class CloudTest {
    @get:Rule val tmp = TemporaryFolder()
    private val http = OkHttpClient(); private val web = ArrayList<MockWebServer>()
    @Before fun ready() { Disk.bridge = null }
    @After fun stop() = web.forEach { it.shutdown() }
    private fun serve(k: Protocol) = Fake(k).also { f -> val s = MockWebServer(); web += s; s.dispatcher = f; s.start(); f.base = s.url("/") }
    private fun fs(f: Fake, ids: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()): RemoteFs { val b = f.base.toString().trimEnd('/'); val t = Tokens { fresh -> if (fresh) f.token else "eski".takeIf { f.refreshed < 0 } ?: f.token }
        return when (f.kind) { Protocol.GDRIVE -> DriveFs(http, t, ids, b); Protocol.DROPBOX -> DropboxFs(http, t, "$b/2", "$b/2"); Protocol.ONEDRIVE -> OneDriveFs(http, t, "$b/v1.0"); else -> BoxFs(http, t, ids, "$b/2.0", "$b/api/2.0") } }
    private val all = listOf(Protocol.GDRIVE, Protocol.DROPBOX, Protocol.ONEDRIVE, Protocol.BOX)
    private fun bytes(n: Int) = ByteArray(n).also { java.util.Random(7).nextBytes(it) }

    /** Bütün sürücülerde aynı senaryo: klasör, Türkçe ad, küçük ve parçalı büyük dosya, kopan bağlantı, indirme, silme. */
    private fun story(name: String, x: RemoteFs, cut: () -> Unit) {
        val src = tmp.newFolder(name); val big = bytes(12_345_678); File(src, "Köy düğünü #1 %20+.mp4").writeBytes(big); File(src, "bos.txt").writeText(""); File(src, "alt klasör/iç").mkdirs(); File(src, "alt klasör/iç/not & 'soru?'.txt").writeText("selam"); repeat(4) { File(src, "ek$it.txt").writeText("$it") }
        assertEquals(name, emptyList<RemoteItem>(), x.list("/"))
        cut(); val p = Progress(); RemoteOps.upload(x, src.listFiles()!!.toList(), "/", p); assertTrue("ilerleme", p.done >= big.size)
        assertEquals(name, src.list()!!.toSet(), x.list("/").map { it.name }.toSet()); assertEquals(big.size.toLong(), x.list("/").first { it.name.startsWith("Köy") }.size); assertTrue(x.list("/").first { it.name == "alt klasör" }.isDir); assertTrue(x.list("/").first { it.name == "bos.txt" }.modified > 1_700_000_000_000)
        // Aynı adla yeniden yüklenen dosya eskisinin üstüne yazılmaz.
        File(src, "ek0.txt").writeText("yeni"); RemoteOps.upload(x, listOf(File(src, "ek0.txt")), "/", Progress()); assertTrue(x.list("/").any { it.name == "ek0 (1).txt" })
        val dst = tmp.newFolder("$name-inen"); cut(); RemoteOps.download(x, "/", x.list("/").filter { !it.name.startsWith("ek0") }, dst, Progress()); File(src, "ek0.txt").delete()
        fun tree(d: File) = d.walk().filter { it.isFile }.associate { it.relativeTo(d).path to it.readBytes().contentHashCode() }
        assertEquals(name, tree(src), tree(dst))
        x.mkdir("/yeni"); assertEquals(emptyList<RemoteItem>(), x.list("/yeni")); x.delete("/yeni", true); x.delete("/alt klasör", true); x.delete("/bos.txt", false)
        assertEquals(setOf("Köy düğünü #1 %20+.mp4", "ek0.txt", "ek0 (1).txt", "ek1.txt", "ek2.txt", "ek3.txt"), x.list("/").map { it.name }.toSet())
        assertTrue(name, runCatching { x.list("/olmayan") }.exceptionOrNull() is java.io.FileNotFoundException); assertTrue(name, runCatching { x.download("/olmayan.txt", java.io.ByteArrayOutputStream()) }.exceptionOrNull() is java.io.FileNotFoundException)
    }
    @Test fun drive() = serve(Protocol.GDRIVE).let { f -> story("drive", fs(f)) { f.cut = 1 }; assertEquals("Armageddon", f.kids("root").single().name) }
    @Test fun dropbox() = serve(Protocol.DROPBOX).let { f -> story("dropbox", fs(f)) { f.cut = 1 } }
    @Test fun onedrive() = serve(Protocol.ONEDRIVE).let { f -> story("onedrive", fs(f)) { f.cut = 1 } }
    @Test fun box() = serve(Protocol.BOX).let { f -> story("box", fs(f)) {} }
    /** wsgidav ile gerçek sunucu; DAV ortam değişkeni adresi verir. */
    @Test fun webdav() { val a = System.getenv("DAV").orEmpty(); assumeTrue(a.isNotEmpty()); val x = WebDavFs(http, a, "ayşe", "parola ş1"); story("webdav", x) {}; x.list("/").forEach { x.delete("/" + it.name, it.isDir) }
        assertTrue(runCatching { WebDavFs(http, a, "ayşe", "yanlış").list("/") }.exceptionOrNull() is AuthException) }

    @Test fun troubles() = all.forEach { k ->
        val f = serve(k); val x = fs(f); x.list("/"); f.serverErrors = 1; assertEquals(0, x.list("/").size)
        f.full = true; val file = tmp.newFile("dolu$k").apply { writeText("x") }; assertTrue("$k", runCatching { RemoteOps.upload(x, listOf(file), "/", Progress()) }.exceptionOrNull() is CloudFull); f.full = false
        // Yarıda iptal edilen yükleme buluta bozuk dosya bırakmaz.
        val p = Progress(); val big = tmp.newFile("iptal$k").apply { writeBytes(bytes(9_000_000)) }; val t = Thread { while (p.done.compareTo(3_000_000L) < 0) Thread.sleep(1); p.cancelled = true }.apply { start() }
        assertTrue("$k", runCatching { RemoteOps.upload(x, listOf(big), "/", p) }.exceptionOrNull() is java.util.concurrent.CancellationException); t.join(); assertEquals("$k", 0, x.list("/").size)
    }
    /** Drive'da aynı adda iki dosya olabilir; ikisi de görünür ve doğru olan iner. */
    @Test fun sameNames() { val f = serve(Protocol.GDRIVE); val x = fs(f); x.list("/"); val r = f.kids("root").single().id; f.put("a.txt", r, false, "bir".toByteArray()); f.put("a.txt", r, false, "iki".toByteArray()); f.put("x/y.txt", r, false, "üç".toByteArray())
        assertEquals(listOf("a.txt", "a (2).txt", "x_y.txt"), x.list("/").map { it.name })
        fun grab(n: String): String { val o = java.io.ByteArrayOutputStream(); x.download("/" + n, o); return String(o.toByteArray()) }
        assertEquals("iki", grab("a (2).txt")); assertEquals("üç", grab("x_y.txt")) }
    /** Başka yerden silinip yeniden açılan klasörün eski kimliği kullanılmaz. */
    @Test fun staleIds() { val f = serve(Protocol.BOX); val ids = java.util.concurrent.ConcurrentHashMap<String, String>(); val x = fs(f, ids); x.mkdir("/k"); x.list("/k"); val old = f.at("/k")!!.id; f.nodes.remove(old); val n = f.put("k", "0", true); f.put("b.txt", n.id, false); assertEquals(listOf("b.txt"), fs(f, ids).list("/k").map { it.name }) }

    // ---- Giriş
    private fun ctx() = (RuntimeEnvironment.getApplication() as Context)
    private fun clouds(f: Fake): Pair<Clouds, ServerStore> { val b = f.base.toString().trimEnd('/'); val st = ServerStore(ctx(), secrets()); return Clouds(ctx(), st, Clouds.Ids(true, "dk", "od", "bx", "gizli", b, b, b, b)) to st }
    private fun secrets() = object : Secrets { override fun encryptSecret(s: String) = "x" + s.reversed(); override fun decryptSecret(s: String) = s.drop(1).reversed() }
    private fun wait(c: Clouds): Clouds.State { val end = System.currentTimeMillis() + 10_000; while (System.currentTimeMillis() < end) { val s = c.state.value; if (s is Clouds.State.Done || s is Clouds.State.Failed) return s; Thread.sleep(10) }; error("bitmedi ${c.state.value}") }

    @Test fun signIn() = listOf(Protocol.DROPBOX to "ayse@example.com", Protocol.ONEDRIVE to "ali@example.com", Protocol.BOX to "can@example.com").forEach { (k, mail) ->
        ctx().getSharedPreferences("servers", 0).edit().clear().commit()
        val f = serve(k); val (c, st) = clouds(f); val u = c.begin(k); if (k != Protocol.ONEDRIVE) assertEquals("https", u.scheme); assertEquals(Clouds.BACK, u.getQueryParameter("redirect_uri")); assertEquals("code", u.getQueryParameter("response_type")); assertEquals(k != Protocol.BOX, u.getQueryParameter("code_challenge_method") == "S256"); assertFalse("gizli" in u.toString())
        // Başka birinin yolladığı bağlantı işe yaramaz.
        c.returned(Uri.parse(Clouds.BACK + "?code=kod1&state=baska")); assertEquals(Clouds.State.Idle, c.state.value); assertEquals(0, st.list().size)
        val back = Uri.parse(Clouds.BACK + "?code=kod1&state=" + Uri.encode(u.getQueryParameter("state"))); c.returned(back)
        val s = (wait(c) as Clouds.State.Done).server; assertEquals(mail, s.user); assertEquals("r1", st.list().single().password); c.stop()
        c.returned(back); Thread.sleep(50); assertEquals("aynı dönüş ikinci kez geçmez", Clouds.State.Idle, c.state.value)
        val raw = ctx().getSharedPreferences("servers", 0).getString("list", "")!!; assertFalse("anahtar açık yazılmaz", "\"r1\"" in raw)
        // Süresi dolan anahtar kendiliğinden yenilenir, değişen yenileme anahtarı saklanır.
        f.token = "bitti"; assertEquals(0, c.open(s).list("/").size); assertEquals(1, f.refreshed); assertEquals(if (k == Protocol.DROPBOX) "r1" else "r2", st.list().single().password)
        f.token = "bitti"; f.refresh = "iptal"; assertTrue(runCatching { c.open(s).list("/") }.exceptionOrNull() is Reconnect)
        // Yeniden bağlanınca aynı satır güncellenir.
        f.refresh = "r9"; f.token = "t9"; val u2 = c.begin(k); c.returned(Uri.parse(Clouds.BACK + "?code=kod1&state=" + Uri.encode(u2.getQueryParameter("state")))); assertEquals(s.id, (wait(c) as Clouds.State.Done).server.id); assertEquals(1, st.list().size); assertEquals(0, c.open(s).list("/").size)
    }
    @Test fun refusedSignIn() { val f = serve(Protocol.DROPBOX); val (c, st) = clouds(f); val u = c.begin(Protocol.DROPBOX); c.returned(Uri.parse(Clouds.BACK + "?error=access_denied&state=" + Uri.encode(u.getQueryParameter("state")))); assertEquals(Clouds.State.Idle, c.state.value); assertEquals(0, st.list().size)
        assertEquals(emptyList<Protocol>(), Clouds(ctx(), st, Clouds.Ids(false, "", "", "", "")).offered); assertEquals(4, c.offered.size) }
    @Test fun addresses() { assertEquals("https://bulut.site.com/remote.php/webdav", Clouds.davAddress(" bulut.site.com/ ", true)); assertEquals("https://a.b/remote.php/dav/files/x", Clouds.davAddress("https://a.b/remote.php/dav/files/x/", true)); assertEquals("http://192.168.1.5:5005/ev", Clouds.davAddress("http://192.168.1.5:5005/ev", false)) }
}
