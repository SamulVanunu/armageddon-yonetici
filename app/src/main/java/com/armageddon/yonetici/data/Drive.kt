package com.armageddon.yonetici.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Sunucu "bu dosyada yetkin yok" dedi ya da yer yalnız okunabilir. */
class NoRight : IOException("no right")

/** [limit] 0 ise sınır yoktur. [drives]: hesabın ortak drive'ı var. */
data class Quota(val mail: String, val used: Long, val limit: Long, val trash: Long, val drives: Boolean)

/** Dosyayı indirmeden bulutun içinde düzenleyebilen hizmet. */
interface Arranges {
    fun rename(path: String, name: String)
    fun move(path: String, toDir: String, name: String)
    fun copy(path: String, isDir: Boolean, toDir: String, name: String, p: Progress)
    fun quota(): Quota
}

/**
 * Google Drive API v3, tam erişim. Yolun ilk parçası bölümdür: [MINE] Drive'ım, [SHARED] benimle paylaşılanlar,
 * [DRIVES] ortak drive'lar. Kısayollar gösterdikleri dosya gibi açılır, ama taşıma ve silme kısayolun kendisine uygulanır.
 */
class DriveFs(http: OkHttpClient, tokens: Tokens, private val ids: MutableMap<String, String>, private val api: String = "https://www.googleapis.com") : IdFs(http, tokens, ids), Arranges {
    private val files = "$api/drive/v3/files"
    private fun url(tail: String = "", vararg q: Pair<String, String>) = (files + tail).toHttpUrl().newBuilder().addQueryParameter("supportsAllDrives", "true").apply { q.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
    private fun search(q: String, drive: String?, page: String?) = json(Request.Builder().url(url("", "q" to q, "includeItemsFromAllDrives" to "true", "spaces" to "drive", "pageSize" to "1000", "orderBy" to "createdTime",
        "fields" to "nextPageToken,files(id,name,mimeType,size,modifiedTime,webViewLink,shortcutDetails(targetId,targetMimeType))").newBuilder().apply {
        if (drive != null) { addQueryParameter("corpora", "drive"); addQueryParameter("driveId", drive) }; if (page != null) addQueryParameter("pageToken", page) }.build()).build())
    private fun pages(get: (String?) -> JSONObject, each: (JSONObject) -> Unit) { var page: String? = null; do { val o = get(page); each(o); page = o.optString("nextPageToken").ifEmpty { null } } while (page != null) }
    private fun drives(size: Int, page: String?) = json(Request.Builder().url("$api/drive/v3/drives".toHttpUrl().newBuilder().addQueryParameter("pageSize", "$size").addQueryParameter("fields", "nextPageToken,drives(id,name)").apply { if (page != null) addQueryParameter("pageToken", page) }.build()).build())

    // Yol dışındaki bilgiler aynı yerde, yolla karışmayacak bir işaretle durur: klasörün bağlı olduğu ortak drive ve Google belgesinin türü.
    private fun driveOf(id: String) = ids["\u0001$id"]
    private fun typeOf(id: String) = ids["\u0002$id"]

    override fun root() = ROOT
    override fun children(id: String): List<Found> {
        val out = ArrayList<Found>()
        fun part(name: String, x: String) = Found(x, RemoteItem(name, true, 0, 0))
        when (id) {
            ROOT -> { out += part(MINE, "root"); out += part(SHARED, SHARED_ID); out += part(DRIVES, DRIVES_ID) }
            DRIVES_ID -> pages({ drives(100, it) }) { o -> o.getJSONArray("drives").objects().forEach { d -> val x = d.getString("id"); ids["\u0001$x"] = x; out += part(d.getString("name"), x) } }
            else -> { val drive = driveOf(id); pages({ search(if (id == SHARED_ID) "sharedWithMe = true and trashed = false" else "'$id' in parents and trashed = false", drive, it) }) { o -> o.getJSONArray("files").objects().forEach { out += found(it, drive) } } }
        }
        return out
    }
    private fun found(f: JSONObject, drive: String?): Found {
        val own = f.getString("id"); val to = f.optJSONObject("shortcutDetails")?.takeIf { it.has("targetId") }
        val id = to?.getString("targetId") ?: own; val type = to?.optString("targetMimeType") ?: f.optString("mimeType"); val dir = type == DIR
        if (dir && drive != null && to == null) ids["\u0001$id"] = drive
        val google = !dir && type.startsWith(GOOGLE); if (google) ids["\u0002$id"] = type
        val save = EXPORT[type]
        return Found(id, RemoteItem(f.getString("name"), dir, f.optString("size").toLongOrNull() ?: 0, time(f.optString("modifiedTime")), save?.first.orEmpty(), if (google) f.optString("webViewLink").ifEmpty { null } else null, !google || save != null), own)
    }

    override fun download(path: String, out: OutputStream) = at(path) { id ->
        val type = typeOf(id)
        if (type == null) pull(out) { Request.Builder().url(url("/$id", "alt" to "media")).build() }
        else {
            // Google belgesi Office dosyasına çevrilerek iner. Çevrilen dosya her seferinde baştan üretildiği için kaldığı yerden sürmez.
            val mime = (EXPORT[type] ?: throw NoRight()).second
            try { pull(out, resume = false) { Request.Builder().url(url("/$id/export", "mimeType" to mime)).build() } }
            catch (e: HttpFail) {
                // 10 MB'tan büyük belgeler için ayrı bir adres verilir.
                if ("exportSizeLimitExceeded" !in e.text) throw e
                val big = json(Request.Builder().url(url("/$id", "fields" to "exportLinks")).build()).optJSONObject("exportLinks")?.optString(mime).orEmpty().ifEmpty { throw e }.toHttpUrl()
                if (big.host != api.toHttpUrl().host && !(big.isHttps && big.host.endsWith(".google.com"))) throw e
                pull(out, resume = false) { Request.Builder().url(big).build() }
            }
        }
    }

    private fun make(o: JSONObject, parent: String) = json(Request.Builder().url(url("", "fields" to "id")).post(o.put("parents", JSONArray().put(parent)).body()).build()).getString("id")
    /** [dir] içine yazılabilen gerçek bir klasörün kimliğini verir. */
    private fun <T> into(dir: String, f: (String) -> T): T = at(dir) { if (it in PARTS) throw NoRight(); f(it) }
    private fun <T> own(path: String, f: (String) -> T): T = at(path) { if (it in PARTS || path.count { c -> c == '/' } < 2 || parent(path) == "/$DRIVES") throw NoRight(); f(ownId(path) ?: it) }

    override fun upload(path: String, input: InputStream, size: Long) {
        val meta = JSONObject().put("name", last(path)).put("mimeType", mimeOf(last(path)))
        if (size == 0L) return into(parent(path)) { know(path, make(meta, it)) }
        val to = into(parent(path)) { id ->
            send(Request.Builder().url("$api/upload/drive/v3/files?uploadType=resumable&supportsAllDrives=true&fields=id").header("X-Upload-Content-Length", "$size").post(meta.put("parents", JSONArray().put(id)).body()).build()).use { it.header("Location") ?: throw IOException("Drive") }
        }
        fun sent(r: Response) = r.use { if (it.code != 308) it.body?.string()?.let { t -> runCatching { know(path, JSONObject(t).getString("id")) } } }
        pieces(input, size, { b, off, n, pos -> sent(send(Request.Builder().url(to).header("Content-Range", "bytes $pos-${pos + n - 1}/$size").put(b.toRequestBody(BYTES, off, n)).build())) }) {
            send(Request.Builder().url(to).header("Content-Range", "bytes */$size").put(ByteArray(0).toRequestBody(BYTES)).build()).use { if (it.code == 308) it.header("Range")?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0 else size }
        }
    }
    override fun mkdir(path: String) = into(parent(path)) { know(path, make(JSONObject().put("name", last(path)).put("mimeType", DIR), it)); driveOf(it)?.let { d -> at(path) { x -> ids["\u0001$x"] = d } }; Unit }

    private fun patch(id: String, o: JSONObject, vararg q: Pair<String, String>) = quiet(Request.Builder().url(url("/$id", "fields" to "id", *q)).patch(o.body()).build())
    /** Drive'ın çöp kutusuna gider; oradan 30 gün içinde geri alınabilir. */
    override fun delete(path: String, isDir: Boolean) { own(path) { patch(it, JSONObject().put("trashed", true)) }; forget(path) }
    override fun rename(path: String, name: String) { own(path) { patch(it, JSONObject().put("name", name)) }; forget(path) }
    override fun move(path: String, toDir: String, name: String) {
        if (inside(path, toDir)) throw IntoItselfException()
        own(path) { id -> into(toDir) { to ->
            val old = json(Request.Builder().url(url("/$id", "fields" to "parents")).build()).optJSONArray("parents")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
            patch(id, JSONObject().put("name", name), "addParents" to realId(to), "removeParents" to old.joinToString(","))
        } }
        forget(path)
    }
    private fun realId(id: String) = if (id == "root") json(Request.Builder().url(url("/root", "fields" to "id")).build()).getString("id") else id
    private fun inside(path: String, dir: String) = dir == path || dir.startsWith("$path/")

    override fun copy(path: String, isDir: Boolean, toDir: String, name: String, p: Progress) {
        if (isDir && inside(path, toDir)) throw IntoItselfException()
        val own = own(path) { it }
        at(path) { id -> into(toDir) { to -> duplicate(Found(id, RemoteItem(name, isDir, 0, 0), own), name, to, p) } }
    }
    /** Drive klasörü tek seferde kopyalamaz; klasör açılır, içindekiler tek tek kopyalanır. */
    private fun duplicate(f: Found, name: String, to: String, p: Progress) {
        p.check(); p.file(name)
        when {
            f.own != f.id -> make(JSONObject().put("name", name).put("mimeType", LINK).put("shortcutDetails", JSONObject().put("targetId", f.id)), to)
            f.item.isDir -> {
                val kids = children(f.id); p.total += kids.size; val at = make(JSONObject().put("name", name).put("mimeType", DIR), to)
                kids.forEach { duplicate(it, it.item.name, at, p) }
            }
            else -> quiet(Request.Builder().url(url("/${f.id}/copy", "fields" to "id")).post(JSONObject().put("name", name).put("parents", JSONArray().put(to)).body()).build())
        }
        p.add(1)
    }

    override fun quota(): Quota {
        val o = json(Request.Builder().url("$api/drive/v3/about?fields=user(emailAddress),storageQuota(limit,usage,usageInDriveTrash)").build()); val q = o.optJSONObject("storageQuota") ?: JSONObject()
        fun n(k: String) = q.optString(k).toLongOrNull() ?: 0
        return Quota(o.optJSONObject("user")?.optString("emailAddress").orEmpty(), n("usage"), n("limit"), n("usageInDriveTrash"), runCatching { drives(1, null).getJSONArray("drives").length() > 0 }.getOrDefault(false))
    }

    companion object {
        const val MINE = "mine"; const val SHARED = "shared"; const val DRIVES = "drives"
        private const val ROOT = "?root"; private const val SHARED_ID = "?shared"; private const val DRIVES_ID = "?drives"
        private val PARTS = setOf(ROOT, SHARED_ID, DRIVES_ID)
        private const val GOOGLE = "application/vnd.google-apps."; private const val DIR = "${GOOGLE}folder"; private const val LINK = "${GOOGLE}shortcut"
        private const val OFFICE = "application/vnd.openxmlformats-officedocument."
        /** Google belgesinin indirilirken aldığı uzantı ve tür. */
        private val EXPORT = mapOf(
            "${GOOGLE}document" to (".docx" to "${OFFICE}wordprocessingml.document"), "${GOOGLE}spreadsheet" to (".xlsx" to "${OFFICE}spreadsheetml.sheet"),
            "${GOOGLE}presentation" to (".pptx" to "${OFFICE}presentationml.presentation"), "${GOOGLE}drawing" to (".png" to "image/png"),
        )
        /** Bölümün kendisinde yeni klasör açılamaz, dosya bırakılamaz. */
        fun canWrite(path: String) = path != "/$SHARED" && path != "/$DRIVES" && path != "/"
        fun isPart(path: String) = path == "/$MINE" || path == "/$SHARED" || path == "/$DRIVES"
    }
}
