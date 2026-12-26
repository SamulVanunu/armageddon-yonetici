package com.armageddon.yonetici.data

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class CloudFull : IOException("cloud full")
class HttpFail(val code: Int, val text: String) : IOException("HTTP $code" + brief(text)) {
    companion object {
        private fun brief(t: String): String = runCatching {
            val o = JSONObject(t); val e = o.opt("error")
            (e as? JSONObject)?.optString("message")?.ifEmpty { null } ?: o.optString("error_description").ifEmpty { null } ?: o.optString("error_summary").ifEmpty { null } ?: o.optString("message").ifEmpty { null } ?: (e as? String)
        }.getOrNull()?.let { ": " + it.take(90) }.orEmpty()
    }
}
/** Geçerli erişim anahtarını verir. [fresh] doğruysa saklanan geçersiz sayılır ve yenisi alınır. */
fun interface Tokens { fun get(fresh: Boolean): String }

private val JSON = "application/json; charset=utf-8".toMediaType()
private val BYTES = "application/octet-stream".toMediaType()
/** Drive 256 KB, OneDrive 320 KB'nin katını ister; 5 MB ikisine de uyar. */
private const val CHUNK = 5 * 1024 * 1024
private fun JSONObject.body() = toString().toRequestBody(JSON)
private fun time(s: String?): Long = runCatching { Instant.parse(s).toEpochMilli() }.recoverCatching { ZonedDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(0)
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun parent(p: String) = p.substringBeforeLast('/').ifEmpty { "/" }
private fun last(p: String) = p.substringAfterLast('/')
/** Adında "/" gibi klasör ayıracı olan bulut dosyası yolları bozmasın. */
private fun tame(n: String) = n.map { if (it == '/' || it == '\\' || it < ' ') '_' else it }.joinToString("").let { if (it.isBlank() || it == "." || it == "..") "_" else it }

abstract class HttpFs(private val http: OkHttpClient, private val tokens: Tokens?) : RemoteFs {
    protected fun json(r: Request, safe: Boolean = false) = JSONObject(send(r, safe = safe).use { it.body!!.string() })
    protected fun quiet(r: Request) { send(r).close() }

    /** [safe]: yeniden yollamak ikinci bir iş yaptırmaz (yalnız okuyan POST gibi). */
    protected fun send(r: Request, auth: Boolean = true, safe: Boolean = false): Response {
        var tries = 0; var fresh = false
        while (true) {
            val q = if (auth && tokens != null) r.newBuilder().header("Authorization", "Bearer " + tokens.get(fresh)).build() else r
            val x = http.newCall(q).execute()
            // 308: Drive "devam et" yanıtı
            if (x.isSuccessful || x.code == 308) return x
            val text = runCatching { x.peekBody(8192).string() }.getOrDefault(""); val wait = x.header("Retry-After")?.toLongOrNull(); x.close()
            val busy = x.code == 429 || (x.code == 403 && "ateLimitExceeded" in text)
            val again = r.body?.isOneShot() != true && (busy || (x.code in 500..504 && (safe || r.method in setOf("GET", "PROPFIND", "PUT", "DELETE"))))
            if (x.code == 401 && auth && tokens != null && !fresh && r.body?.isOneShot() != true) fresh = true
            else if (again && tries < 3) nap((wait ?: (1L shl tries)).coerceIn(1, 20) * 1000).also { tries++ }
            else throw fail(x.code, text)
        }
    }
    protected fun nap(ms: Long) = try { Thread.sleep(ms) } catch (e: InterruptedException) { throw InterruptedIOException() }
    private fun fail(code: Int, text: String): IOException = when {
        code == 401 -> AuthException()
        code == 507 || listOf("storageQuotaExceeded", "insufficient_space", "quotaLimitReached", "storage_limit_exceeded").any { it in text } -> CloudFull()
        code == 404 || (code == 409 && "not_found" in text) -> FileNotFoundException("HTTP $code")
        else -> HttpFail(code, text)
    }

    private class Broken(val real: IOException) : Exception()
    /** Bağlantı koparsa indirme kaldığı bayttan sürer. Diske yazma hatası ya da iptal ise hemen dışarı çıkar. */
    protected fun pull(out: OutputStream, auth: Boolean = true, make: () -> Request) {
        var done = 0L; var tries = 0; val b = ByteArray(1 shl 16)
        while (true) {
            try {
                val r = make().newBuilder().header("Accept-Encoding", "identity").apply { if (done > 0) header("Range", "bytes=$done-") }.build()
                val x = try { send(r, auth) } catch (e: IOException) { if (done == 0L || e is HttpFail || e is AuthException || e is FileNotFoundException) throw e else throw Broken(e) }
                x.use {
                    val i = x.body!!.byteStream()
                    fun read() = try { i.read(b) } catch (e: IOException) { throw Broken(e) }
                    if (done > 0 && x.code != 206) { var left = done; while (left > 0) { val n = try { i.skip(left) } catch (e: IOException) { throw Broken(e) }; if (n > 0) left -= n else if (i.read() < 0) throw IOException("kısa") else left-- } }
                    while (true) { val n = read(); if (n < 0) break; out.write(b, 0, n); done += n; tries = 0 }
                }
                return
            } catch (e: Broken) { if (++tries > 5) throw e.real; nap(1000L * tries) }
        }
    }

    /** Akıştan gelen gövde; bir kez okunabilir. */
    protected fun stream(i: InputStream, size: Long) = object : RequestBody() {
        override fun contentType() = BYTES
        override fun contentLength() = size
        override fun isOneShot() = true
        override fun writeTo(sink: BufferedSink) { val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; sink.write(b, 0, n) } }
    }

    /**
     * Büyük dosyayı parça parça yollar. [put] parçanın bir kısmını yollar; bağlantı koparsa [where] sunucunun
     * kaçıncı bayta kadar aldığını söyler ve yalnız eksik kalan yeniden gider.
     */
    protected fun pieces(i: InputStream, size: Long, put: (ByteArray, Int, Int, Long) -> Unit, where: () -> Long) {
        val buf = ByteArray(minOf(size, CHUNK.toLong()).toInt()); var at = 0L
        while (at < size) {
            val want = minOf(buf.size.toLong(), size - at).toInt(); var n = 0
            while (n < want) { val k = i.read(buf, n, want - n); if (k < 0) throw IOException("dosya değişti"); n += k }
            var from = 0; var tries = 0
            while (from < n) {
                try { put(buf, from, n - from, at + from); from = n }
                catch (e: IOException) {
                    if (e is AuthException || e is CloudFull || e is FileNotFoundException || (e is HttpFail && e.code in 400..499 && e.code != 408 && e.code != 409 && e.code != 416) || ++tries > 5) throw e
                    nap(1000L * tries)
                    val got = try { where() } catch (x: IOException) { if (x is HttpFail) throw x else continue }
                    if (got < at || got > at + n) throw e
                    from = (got - at).toInt()
                }
            }
            at += n
        }
    }
    override fun close() {}
}

/** Nextcloud, Yandex Disk, pCloud ve WebDAV konuşan her sunucu. */
class WebDavFs(http: OkHttpClient, address: String, user: String, password: String) :
    HttpFs(http.newBuilder().followSslRedirects(false).readTimeout(java.time.Duration.ofMinutes(5)).build(), null) {
    private val base: HttpUrl = address.toHttpUrlOrNull() ?: throw IOException(address)
    private val auth = Credentials.basic(user, password, Charsets.UTF_8)
    private fun url(path: String, dir: Boolean) = base.newBuilder().apply {
        if (base.pathSegments.last().isEmpty()) removePathSegment(base.pathSize - 1)
        path.split('/').filter { it.isNotEmpty() }.forEach { addPathSegment(it) }
        if (dir) addPathSegment("")
    }.build()
    private fun req(u: HttpUrl) = Request.Builder().url(u).header("Authorization", auth)

    override fun list(path: String): List<RemoteItem> {
        val u = url(path, true)
        val x = send(req(u).header("Depth", "1").method("PROPFIND", ASK.toRequestBody("application/xml; charset=utf-8".toMediaType())).build())
        val all = x.use { if (it.code != 207) throw HttpFail(it.code, ""); parse(it.body!!.byteStream()) }
        val me = u.pathSegments.filter { it.isNotEmpty() }
        val own = all.firstOrNull { it.first == me } ?: all.minByOrNull { it.first.size }?.takeIf { it.second.isDir }
        return all.filter { it !== own && it.first.isNotEmpty() }.map { it.second }.filter { isSafeRemoteName(it.name) }
    }
    private fun parse(i: InputStream): List<Pair<List<String>, RemoteItem>> {
        val p = android.util.Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(i, null) }
        val out = ArrayList<Pair<List<String>, RemoteItem>>(); var href = ""; var dir = false; var size = 0L; var mod = 0L
        try {
            while (true) when (p.next()) {
                XmlPullParser.END_DOCUMENT -> return out
                XmlPullParser.START_TAG -> if (p.namespace == "DAV:") when (p.name) {
                    "response" -> { href = ""; dir = false; size = 0; mod = 0 }
                    "href" -> if (href.isEmpty()) href = p.nextText().trim()
                    "collection" -> dir = true
                    "getcontentlength" -> size = p.nextText().trim().toLongOrNull() ?: 0
                    "getlastmodified" -> mod = p.nextText().trim().let { t -> runCatching { ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrDefault(0) }
                }
                XmlPullParser.END_TAG -> if (p.namespace == "DAV:" && p.name == "response") {
                    val raw = if ("://" in href.substringBefore('?')) "/" + href.substringAfter("://").substringAfter('/', "") else href
                    val seg = raw.split('/').filter { it.isNotEmpty() }.map { s -> runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s) }
                    out += seg to RemoteItem(seg.lastOrNull().orEmpty(), dir, size, mod)
                }
            }
        } catch (e: org.xmlpull.v1.XmlPullParserException) { throw IOException("WebDAV") }
    }
    override fun download(path: String, out: OutputStream) = pull(out) { req(url(path, false)).build() }
    override fun upload(path: String, input: InputStream, size: Long) {
        try { quiet(req(url(path, false)).put(stream(input, size)).build()) }
        // Yarım kalan dosya sunucuda bozuk hâlde durmasın. Ad zaten boştaydı, başka dosya silinmez.
        catch (t: Throwable) { if (t !is AuthException) runCatching { delete(path, false) }; throw t }
    }
    override fun mkdir(path: String) = quiet(req(url(path, true)).method("MKCOL", null).build())
    override fun delete(path: String, isDir: Boolean) = quiet(req(url(path, isDir)).delete().build())
    private companion object { const val ASK = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>" }
}

/** Dosyaları yolla değil kimlikle bulan bulutlar. [ids] yol → kimlik; ekranlar arasında saklanır. */
abstract class IdFs(http: OkHttpClient, tokens: Tokens, private val ids: MutableMap<String, String>) : HttpFs(http, tokens) {
    protected class Found(val id: String, val item: RemoteItem)
    protected abstract fun root(): String
    protected abstract fun children(id: String): List<Found>
    private fun id(path: String): String {
        val p = path.trimEnd('/').ifEmpty { "/" }
        ids[p]?.let { return it }
        if (p == "/") return root().also { ids["/"] = it }
        read(parent(p)); return ids[p] ?: throw FileNotFoundException(p)
    }
    private fun read(path: String): List<RemoteItem> {
        val p = path.trimEnd('/'); val taken = HashSet<String>(); val out = ArrayList<RemoteItem>()
        for (f in children(id(path))) {
            // Bu bulutlarda aynı klasörde aynı adlı iki dosya olabilir; ikincisi numarayla gösterilir.
            val n = tame(f.item.name); var name = n; var k = 2
            while (!taken.add(name)) name = if ('.' in n && !f.item.isDir) "${n.substringBeforeLast('.')} (${k++}).${n.substringAfterLast('.')}" else "$n (${k++})"
            ids["$p/$name"] = f.id; out += f.item.copy(name = name)
        }
        return out
    }
    /** Saklanan kimlik eskidiyse (dosya başka yerden silinip yeniden açıldıysa) bir kez baştan aranır. */
    protected fun <T> at(path: String, f: (String) -> T): T = try { f(id(path)) } catch (e: FileNotFoundException) { ids.clear(); f(id(path)) }
    override fun list(path: String): List<RemoteItem> = try { read(path) } catch (e: FileNotFoundException) { ids.clear(); read(path) }
    protected fun forget(path: String) { ids.keys.removeAll { it == path || it.startsWith("$path/") } }
    protected fun know(path: String, id: String) { ids[path] = id }
}

/** Google Drive, yalnız "drive.file" izniyle: uygulama yalnız kendi yüklediklerini görür ve hepsi "Armageddon" klasöründe durur. */
class DriveFs(http: OkHttpClient, tokens: Tokens, ids: MutableMap<String, String>, private val api: String = "https://www.googleapis.com") : IdFs(http, tokens, ids) {
    private val files = "$api/drive/v3/files"
    private fun search(q: String, page: String?) = json(Request.Builder().url(files.toHttpUrl().newBuilder().addQueryParameter("q", q).addQueryParameter("spaces", "drive").addQueryParameter("pageSize", "1000")
        .addQueryParameter("orderBy", "createdTime").addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,modifiedTime)").apply { if (page != null) addQueryParameter("pageToken", page) }.build()).build())
    override fun root(): String = search("name = '$HOME' and mimeType = '$DIR' and 'root' in parents and trashed = false", null).getJSONArray("files").objects().firstOrNull()?.getString("id") ?: make(HOME, null)
    private fun make(name: String, parent: String?, type: String = DIR) = json(Request.Builder().url("$files?fields=id").post(JSONObject().put("name", name).put("mimeType", type).apply { if (parent != null) put("parents", JSONArray().put(parent)) }.body()).build()).getString("id")
    override fun children(id: String): List<Found> {
        val out = ArrayList<Found>(); var page: String? = null
        do {
            val o = search("'$id' in parents and trashed = false", page)
            o.getJSONArray("files").objects().forEach { f ->
                val type = f.optString("mimeType"); val dir = type == DIR
                // Google Dokümanlar dosya olarak indirilemez.
                if (dir || !type.startsWith("application/vnd.google-apps")) out += Found(f.getString("id"), RemoteItem(f.getString("name"), dir, f.optString("size").toLongOrNull() ?: 0, time(f.optString("modifiedTime"))))
            }
            page = o.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }
    override fun download(path: String, out: OutputStream) = at(path) { id -> pull(out) { Request.Builder().url("$files/$id?alt=media").build() } }
    override fun upload(path: String, input: InputStream, size: Long) {
        if (size == 0L) return at(parent(path)) { know(path, make(last(path), it, "application/octet-stream")) }
        val to = at(parent(path)) { id ->
            send(Request.Builder().url("$api/upload/drive/v3/files?uploadType=resumable&fields=id").header("X-Upload-Content-Length", "$size")
                .post(JSONObject().put("name", last(path)).put("parents", JSONArray().put(id)).body()).build()).use { it.header("Location") ?: throw IOException("Drive") }
        }
        fun sent(r: Response) = r.use { if (it.code != 308) it.body?.string()?.let { t -> runCatching { know(path, JSONObject(t).getString("id")) } } }
        pieces(input, size, { b, off, n, pos -> sent(send(Request.Builder().url(to).header("Content-Range", "bytes $pos-${pos + n - 1}/$size").put(b.toRequestBody(BYTES, off, n)).build())) }) {
            send(Request.Builder().url(to).header("Content-Range", "bytes */$size").put(ByteArray(0).toRequestBody(BYTES)).build()).use { if (it.code == 308) it.header("Range")?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0 else size }
        }
    }
    override fun mkdir(path: String) { at(parent(path)) { know(path, make(last(path), it)) } }
    override fun delete(path: String, isDir: Boolean) { at(path) { quiet(Request.Builder().url("$files/$it?fields=id").patch(JSONObject().put("trashed", true).body()).build()) }; forget(path) }
    private companion object { const val HOME = "Armageddon"; const val DIR = "application/vnd.google-apps.folder" }
}

class BoxFs(http: OkHttpClient, tokens: Tokens, ids: MutableMap<String, String>, private val api: String = "https://api.box.com/2.0", private val up: String = "https://upload.box.com/api/2.0") : IdFs(http, tokens, ids) {
    override fun root() = "0"
    override fun children(id: String): List<Found> {
        val out = ArrayList<Found>(); var at = 0
        while (true) {
            val o = json(Request.Builder().url("$api/folders/$id/items?fields=type,id,name,size,modified_at&limit=1000&offset=$at").build()); val l = o.getJSONArray("entries").objects()
            l.forEach { f -> val t = f.getString("type"); if (t == "file" || t == "folder") out += Found(f.getString("id"), RemoteItem(f.getString("name"), t == "folder", if (t == "folder") 0 else f.optLong("size"), time(f.optString("modified_at")))) }
            at += l.size; if (l.isEmpty() || at >= o.optInt("total_count")) return out
        }
    }
    override fun download(path: String, out: OutputStream) = at(path) { id -> pull(out) { Request.Builder().url("$api/files/$id/content").build() } }
    override fun upload(path: String, input: InputStream, size: Long) {
        // Ön denetim hem anahtarı tazeler hem yer ve ad sorununu dosya gitmeden bildirir.
        at(parent(path)) { id ->
            val a = JSONObject().put("name", last(path)).put("parent", JSONObject().put("id", id))
            quiet(Request.Builder().url("$api/files/content").method("OPTIONS", JSONObject(a.toString()).put("size", size).body()).build())
            val o = json(Request.Builder().url("$up/files/content").post(MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("attributes", a.toString()).addFormDataPart("file", "dosya", stream(input, size)).build()).build())
            o.optJSONArray("entries")?.optJSONObject(0)?.optString("id")?.ifEmpty { null }?.let { know(path, it) }
        }
    }
    override fun mkdir(path: String) { at(parent(path)) { know(path, json(Request.Builder().url("$api/folders").post(JSONObject().put("name", last(path)).put("parent", JSONObject().put("id", it)).body()).build()).getString("id")) } }
    override fun delete(path: String, isDir: Boolean) { at(path) { quiet(Request.Builder().url(if (isDir) "$api/folders/$it?recursive=true" else "$api/files/$it").delete().build()) }; forget(path) }
}

class DropboxFs(http: OkHttpClient, tokens: Tokens, private val api: String = "https://api.dropboxapi.com/2", private val content: String = "https://content.dropboxapi.com/2") : HttpFs(http, tokens) {
    private fun p(path: String) = if (path == "/") "" else path.trimEnd('/')
    private fun call(what: String, o: JSONObject) = json(Request.Builder().url("$api/$what").post(o.body()).build(), "list_folder" in what)
    /** Başlıkta yalnız ASCII gidebilir; Türkçe harfler \u ile yazılır. */
    private fun arg(o: JSONObject) = o.toString().map { if (it.code in 32..126) it.toString() else "\\u%04x".format(it.code) }.joinToString("")
    private fun data(what: String, o: JSONObject, b: RequestBody) = Request.Builder().url("$content/$what").header("Dropbox-API-Arg", arg(o)).post(b).build()
    override fun list(path: String): List<RemoteItem> {
        var o = call("files/list_folder", JSONObject().put("path", p(path)).put("limit", 2000)); val out = ArrayList<RemoteItem>()
        while (true) {
            o.getJSONArray("entries").objects().forEach { f -> val t = f.optString(".tag"); if (t == "file" || t == "folder") out += RemoteItem(f.getString("name"), t == "folder", f.optLong("size"), time(f.optString("client_modified").ifEmpty { null })) }
            if (!o.optBoolean("has_more")) return out.filter { isSafeRemoteName(it.name) }
            o = call("files/list_folder/continue", JSONObject().put("cursor", o.getString("cursor")))
        }
    }
    override fun download(path: String, out: OutputStream) = pull(out) { Request.Builder().url("$content/files/download").header("Dropbox-API-Arg", arg(JSONObject().put("path", p(path)))).post(ByteArray(0).toRequestBody(null)).build() }
    override fun upload(path: String, input: InputStream, size: Long) {
        val to = JSONObject().put("path", p(path)).put("mode", "add").put("autorename", true).put("mute", true)
        if (size <= CHUNK) { val b = input.readBytes(); quiet(data("files/upload", to, b.toRequestBody(BYTES))); return }
        val sid = json(data("files/upload_session/start", JSONObject().put("close", false), ByteArray(0).toRequestBody(BYTES))).getString("session_id")
        fun cursor(at: Long) = JSONObject().put("session_id", sid).put("offset", at)
        // Sunucunun beklediği yer yalnız yanlış konum yollanınca söylenir; en son bildirdiği tutulur.
        var expect = 0L
        pieces(input, size, { b, off, n, pos ->
            try { quiet(data("files/upload_session/append_v2", JSONObject().put("cursor", cursor(pos)).put("close", false), b.toRequestBody(BYTES, off, n))); expect = pos + n }
            catch (e: HttpFail) { if (e.code == 409) Regex("\"correct_offset\"\\s*:\\s*(\\d+)").find(e.text)?.let { expect = it.groupValues[1].toLong() }; throw e }
        }) { expect }
        quiet(data("files/upload_session/finish", JSONObject().put("cursor", cursor(size)).put("commit", to), ByteArray(0).toRequestBody(BYTES)))
    }
    override fun mkdir(path: String) { call("files/create_folder_v2", JSONObject().put("path", p(path))) }
    override fun delete(path: String, isDir: Boolean) { call("files/delete_v2", JSONObject().put("path", p(path))) }
}

class OneDriveFs(http: OkHttpClient, tokens: Tokens, private val api: String = "https://graph.microsoft.com/v1.0") : HttpFs(http, tokens) {
    private fun u(path: String, tail: String): String {
        val s = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "$api/me/drive/root" + if (s.isEmpty()) (if (tail.isEmpty()) "" else "/$tail") else if (tail.isEmpty()) ":/$s" else ":/$s:/$tail"
    }
    override fun list(path: String): List<RemoteItem> {
        var next: String? = u(path, "children") + "?\$select=name,size,folder,file,lastModifiedDateTime&\$top=999"; val out = ArrayList<RemoteItem>()
        while (next != null) {
            val o = json(Request.Builder().url(next).build())
            o.getJSONArray("value").objects().forEach { f -> val d = f.has("folder"); if (d || f.has("file")) out += RemoteItem(f.getString("name"), d, if (d) 0 else f.optLong("size"), time(f.optString("lastModifiedDateTime"))) }
            next = o.optString("@odata.nextLink").ifEmpty { null }
        }
        return out.filter { isSafeRemoteName(it.name) }
    }
    override fun download(path: String, out: OutputStream) = pull(out) { Request.Builder().url(u(path, "content")).build() }
    override fun upload(path: String, input: InputStream, size: Long) {
        if (size <= CHUNK) { val b = input.readBytes(); quiet(Request.Builder().url(u(path, "content") + "?@microsoft.graph.conflictBehavior=rename").put(b.toRequestBody(BYTES)).build()); return }
        val to = json(Request.Builder().url(u(path, "createUploadSession")).post(JSONObject().put("item", JSONObject().put("@microsoft.graph.conflictBehavior", "rename")).body()).build()).getString("uploadUrl")
        // Yükleme adresi kendi iznini taşır; anahtar eklenmez.
        try {
            pieces(input, size, { b, off, n, pos -> send(Request.Builder().url(to).header("Content-Range", "bytes $pos-${pos + n - 1}/$size").put(b.toRequestBody(BYTES, off, n)).build(), false).close() }) {
                try { send(Request.Builder().url(to).build(), false).use { JSONObject(it.body!!.string()).optJSONArray("nextExpectedRanges")?.optString(0)?.substringBefore('-')?.toLongOrNull() ?: size } } catch (e: FileNotFoundException) { size }
            }
        } catch (t: Throwable) { runCatching { send(Request.Builder().url(to).delete().build(), false).close() }; throw t }
    }
    override fun mkdir(path: String) = quiet(Request.Builder().url(u(parent(path), "children")).post(JSONObject().put("name", last(path)).put("folder", JSONObject()).put("@microsoft.graph.conflictBehavior", "fail").body()).build())
    override fun delete(path: String, isDir: Boolean) = quiet(Request.Builder().url(u(path, "")).delete().build())
}
