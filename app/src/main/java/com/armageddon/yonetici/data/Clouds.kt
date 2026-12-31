package com.armageddon.yonetici.data

import android.accounts.Account
import android.content.Context
import android.net.Uri
import android.util.Base64
import com.armageddon.yonetici.BuildConfig
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** Kayıtlı giriş geçersiz; kullanıcı hesabı yeniden bağlamalı. */
class Reconnect : IOException("reconnect")
/** Google Play hizmetleri bu uygulamayı tanımıyor ya da cihazda yok. */
class GoogleTrouble(val code: Int) : IOException("Google $code")

/**
 * Bulut hesapları: giriş, erişim anahtarını yenileme ve doğru sürücüyü açma. Uygulamanın sunucusu yoktur;
 * telefon doğrudan kullanıcının kendi bulutuyla konuşur. Anahtarlar telefonda şifreli saklanır.
 */
class Clouds(private val c: Context, private val store: ServerStore, private val ids: Ids = Ids(), val accountsEnabled: Boolean = false) {
    /** Uygulamayı bulut hizmetlerine tanıtan kimlikler; boş olan hizmet ekranda çıkmaz. */
    class Ids(val google: Boolean = BuildConfig.GOOGLE_DRIVE, val dropbox: String = BuildConfig.DROPBOX_KEY, val onedrive: String = BuildConfig.ONEDRIVE_ID, val box: String = BuildConfig.BOX_ID, val boxSecret: String = BuildConfig.BOX_SECRET,
        val dropboxApi: String = "https://api.dropboxapi.com", val microsoft: String = "https://login.microsoftonline.com", val graph: String = "https://graph.microsoft.com", val boxApi: String = "https://api.box.com",
        val drive: String = "https://www.googleapis.com", val driveToken: ((String) -> String)? = null)

    private class Way(val login: String, val token: String, val id: String, val secret: String = "", val scope: String = "", val more: Map<String, String> = emptyMap())
    private fun way(p: Protocol) = when (p) {
        Protocol.DROPBOX -> Way("https://www.dropbox.com/oauth2/authorize", "${ids.dropboxApi}/oauth2/token", ids.dropbox, more = mapOf("token_access_type" to "offline", "force_reapprove" to "false"))
        Protocol.ONEDRIVE -> Way("${ids.microsoft}/common/oauth2/v2.0/authorize", "${ids.microsoft}/common/oauth2/v2.0/token", ids.onedrive, scope = "Files.ReadWrite User.Read offline_access", more = mapOf("prompt" to "select_account"))
        Protocol.BOX -> Way("https://account.box.com/api/oauth2/authorize", "${ids.boxApi}/oauth2/token", ids.box, ids.boxSecret)
        else -> error(p)
    }
    val offered: List<Protocol> = buildList {
        if (ids.google) add(Protocol.GDRIVE); if (ids.dropbox.isNotEmpty()) add(Protocol.DROPBOX); if (ids.onedrive.isNotEmpty()) add(Protocol.ONEDRIVE); if (ids.box.isNotEmpty() && ids.boxSecret.isNotEmpty()) add(Protocol.BOX)
    }

    private val http by lazy { OkHttpClient.Builder().connectTimeout(Duration.ofSeconds(15)).readTimeout(Duration.ofSeconds(60)).writeTimeout(Duration.ofSeconds(60)).build() }
    private val paths = ConcurrentHashMap<String, MutableMap<String, String>>()
    fun open(s: Server): RemoteFs = when (s.protocol) {
        Protocol.WEBDAV -> WebDavFs(http, s.host, s.user, s.password)
        Protocol.GDRIVE -> DriveFs(http, { ids.driveToken?.invoke(s.user) ?: googleToken(s.user, it) }, paths.getOrPut(s.id) { ConcurrentHashMap() }, ids.drive)
        Protocol.BOX -> BoxFs(http, tokens(s), paths.getOrPut(s.id) { ConcurrentHashMap() }, "${ids.boxApi}/2.0")
        Protocol.DROPBOX -> DropboxFs(http, tokens(s), "${ids.dropboxApi}/2")
        Protocol.ONEDRIVE -> OneDriveFs(http, tokens(s), "${ids.graph}/v1.0")
        else -> openRemote(s)
    }

    // ---- Erişim anahtarları
    private class Access(val token: String, val until: Long)
    private val live = ConcurrentHashMap<String, Access>()
    private val locks = ConcurrentHashMap<String, Any>()
    private fun tokens(s: Server) = Tokens { fresh ->
        synchronized(locks.getOrPut(s.id) { Any() }) {
            live[s.id]?.takeIf { !fresh && it.until > System.currentTimeMillis() }?.token ?: run {
                // Yenileme anahtarı değişmiş olabilir; hep son kaydedilen kullanılır.
                val now = store.get(s.id) ?: s; val w = way(s.protocol)
                val o = try { form(w.token, mapOf("grant_type" to "refresh_token", "refresh_token" to now.password, "client_id" to w.id, "client_secret" to w.secret, "scope" to w.scope)) }
                catch (e: HttpFail) { throw if (e.code in 400..401 && listOf("invalid_grant", "interaction_required", "expired").any { it in e.text }) Reconnect() else e }
                val next = o.optString("refresh_token")
                if (next.isNotEmpty() && next != now.password) store.save(now.copy(password = next))
                keep(s.id, o)
            }
        }
    }
    private fun keep(id: String, o: JSONObject): String = o.getString("access_token").also { live[id] = Access(it, System.currentTimeMillis() + (o.optLong("expires_in", 3600) - 120) * 1000) }
    private fun form(url: String, f: Map<String, String>): JSONObject {
        val b = FormBody.Builder().apply { f.forEach { (k, v) -> if (v.isNotEmpty()) add(k, v) } }.build()
        http.newCall(Request.Builder().url(url).post(b).build()).execute().use { x -> val t = x.body!!.string(); if (!x.isSuccessful) throw HttpFail(x.code, t); return JSONObject(t) }
    }

    // ---- Tarayıcıda giriş (OAuth, PKCE)
    sealed interface State {
        data object Idle : State
        data object Working : State
        /** TV'de: başka cihazda [url] açılıp [code] girilir. */
        data class Code(val url: String, val code: String) : State
        data class Done(val server: Server) : State
        data class Failed(val why: Throwable?) : State
    }
    val state = MutableStateFlow<State>(State.Idle)
    private val sp = c.getSharedPreferences("bulut", Context.MODE_PRIVATE)
    private fun random() = Base64.encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) }, B64)

    /** Tarayıcıda açılacak giriş adresi. Uygulama arada kapanırsa giriş yine tamamlanabilsin diye beklenen değerler saklanır. */
    fun begin(p: Protocol): Uri {
        val w = way(p); val verifier = random(); val st = random()
        sp.edit().putString("state", st).putString("verifier", verifier).putString("protocol", p.name).putLong("at", System.currentTimeMillis()).commit()
        val u = Uri.parse(w.login).buildUpon().appendQueryParameter("client_id", w.id).appendQueryParameter("response_type", "code").appendQueryParameter("redirect_uri", BACK).appendQueryParameter("state", st)
        if (w.secret.isEmpty()) u.appendQueryParameter("code_challenge", Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), B64)).appendQueryParameter("code_challenge_method", "S256")
        if (w.scope.isNotEmpty()) u.appendQueryParameter("scope", w.scope)
        w.more.forEach { (k, v) -> u.appendQueryParameter(k, v) }
        state.value = State.Idle
        return u.build()
    }
    /** Tarayıcı uygulamaya döndü. Kendi başlatmadığımız ya da eskimiş dönüşler yok sayılır. */
    fun returned(u: Uri) {
        if (u.scheme != Uri.parse(BACK).scheme || u.isOpaque) return
        val want = sp.getString("state", null) ?: return
        if (!MessageDigest.isEqual(want.toByteArray(), u.getQueryParameter("state").orEmpty().toByteArray())) return
        val p = Protocol.valueOf(sp.getString("protocol", null) ?: return); val verifier = sp.getString("verifier", "")!!; val old = System.currentTimeMillis() - sp.getLong("at", 0) > 30 * 60_000
        sp.edit().clear().commit()
        val code = u.getQueryParameter("code")
        // Kullanıcı "İzin verme" dediyse hata gibi gösterilmez.
        if (code == null) { state.value = if (u.getQueryParameter("error") == "access_denied") State.Idle else State.Failed(IOException(u.getQueryParameter("error_description") ?: u.getQueryParameter("error") ?: "")); return }
        if (old) return
        state.value = State.Working
        work { val w = way(p); account(p, form(w.token, mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to BACK, "client_id" to w.id, "client_secret" to w.secret, "code_verifier" to if (w.secret.isEmpty()) verifier else ""))) }
    }
    private fun work(f: () -> Server?) = Thread { try { f()?.let { state.value = State.Done(it) } } catch (t: Throwable) { state.value = State.Failed(t) } }.start()

    private fun account(p: Protocol, o: JSONObject): Server {
        val token = o.getString("access_token"); val refresh = o.optString("refresh_token").ifEmpty { throw IOException("refresh_token") }
        fun ask(r: Request.Builder) = http.newCall(r.header("Authorization", "Bearer $token").build()).execute().use { x -> val t = x.body!!.string(); if (!x.isSuccessful) throw HttpFail(x.code, t); JSONObject(t) }
        val mail = when (p) {
            Protocol.DROPBOX -> ask(Request.Builder().url("${ids.dropboxApi}/2/users/get_current_account").post(ByteArray(0).toRequestBody(null))).optString("email")
            Protocol.ONEDRIVE -> ask(Request.Builder().url("${ids.graph}/v1.0/me?\$select=mail,userPrincipalName")).let { m -> m.optString("mail").takeIf { it.isNotEmpty() && it != "null" } ?: m.optString("userPrincipalName") }
            else -> ask(Request.Builder().url("${ids.boxApi}/2.0/users/me?fields=login")).optString("login")
        }.ifEmpty { p.label }
        return add(p, mail, refresh).also { keep(it.id, o) }
    }
    /** Aynı hesap yeniden bağlanırsa listede ikinci kez çıkmaz. */
    fun add(p: Protocol, user: String, secret: String, host: String = "", name: String = p.label): Server {
        val old = store.list().firstOrNull { it.protocol == p && it.user.equals(user, true) && it.host == host }
        return Server(old?.id ?: java.util.UUID.randomUUID().toString(), old?.name ?: name, p, host, p.port, "/", user, secret).also { live.remove(it.id); paths.remove(it.id); store.save(it) }
    }
    fun remove(s: Server) { live.remove(s.id); paths.remove(s.id); store.remove(s) }

    // ---- Tarayıcısı olmayan cihaz (TV): kod başka telefonda girilir. Yalnız OneDrive destekler.
    @Volatile private var round = 0
    fun byCode(p: Protocol) = p == Protocol.ONEDRIVE
    fun beginCode(p: Protocol) {
        val me = ++round; val w = way(p); state.value = State.Working
        work {
            val o = form("${ids.microsoft}/common/oauth2/v2.0/devicecode", mapOf("client_id" to w.id, "scope" to w.scope)); var gap = o.optLong("interval", 5); val end = System.currentTimeMillis() + o.optLong("expires_in", 900) * 1000
            if (me == round) state.value = State.Code(o.getString("verification_uri"), o.getString("user_code"))
            while (me == round) {
                Thread.sleep(gap * 1000); if (me != round) break
                if (System.currentTimeMillis() > end) throw java.net.SocketTimeoutException()
                val t = try { form(w.token, mapOf("grant_type" to "urn:ietf:params:oauth:grant-type:device_code", "client_id" to w.id, "device_code" to o.getString("device_code"))) }
                catch (e: HttpFail) { when { "authorization_pending" in e.text -> null; "slow_down" in e.text -> { gap += 5; null }; else -> throw e } }
                if (t != null && me == round) return@work account(p, t)
            }
            null
        }
    }
    fun stop() { round++; state.value = State.Idle }

    // ---- Google: telefondaki hesaplar, Play hizmetleri üzerinden
    /** [mail] boşsa hesabı Play hizmetleri sorar. */
    fun googleRequest(mail: String): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE))).apply { if (mail.isNotEmpty()) setAccount(Account(mail, "com.google")) }.build()
    /** Kullanıcı izin ekranında Drive kutusunu işaretlemeden geçmiş olabilir. */
    fun allowed(r: com.google.android.gms.auth.api.identity.AuthorizationResult) = r.accessToken != null && DRIVE in r.grantedScopes
    /** Anahtarın hangi hesaba ait olduğunu Drive'dan öğrenir. */
    fun googleMail(token: String): String = DriveFs(http, { token }, ConcurrentHashMap(), ids.drive).quota().mail.ifEmpty { throw IOException("Google") }
    private fun googleToken(mail: String, fresh: Boolean): String = try {
        val g = Identity.getAuthorizationClient(c)
        fun ask() = Tasks.await(g.authorize(googleRequest(mail)), 45, TimeUnit.SECONDS).let { if (it.hasResolution() || !allowed(it)) throw Reconnect(); it.accessToken!! }
        val t = ask()
        if (!fresh) t else { Tasks.await(g.clearToken(ClearTokenRequest.builder().setToken(t).build()), 20, TimeUnit.SECONDS); ask() }
    } catch (e: ExecutionException) { throw trouble(e.cause) } catch (e: java.util.concurrent.TimeoutException) { throw java.net.SocketTimeoutException() }
    fun trouble(e: Throwable?): Throwable = if (e is ApiException) (if (e.statusCode == 7) java.net.ConnectException() else GoogleTrouble(e.statusCode)) else e ?: IOException("Google")

    companion object {
        /** Giriş bitince tarayıcının döneceği adres; hizmetlere aynen böyle kaydedilir. */
        const val BACK = "com.armageddon.yonetici://bulut"
        private const val DRIVE = "https://www.googleapis.com/auth/drive"
        private const val B64 = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

        fun davAddress(raw: String, nextcloud: Boolean): String {
            var a = raw.trim().trimEnd('/'); if ("://" !in a) a = "https://$a"
            return if (nextcloud && "/remote.php" !in a) "$a/remote.php/webdav" else a
        }
        const val YANDEX = "https://webdav.yandex.com"
        val PCLOUD = listOf("https://webdav.pcloud.com", "https://ewebdav.pcloud.com")
    }
}
