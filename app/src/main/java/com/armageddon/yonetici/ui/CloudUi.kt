package com.armageddon.yonetici.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import android.accounts.AccountManager
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.AuthException
import com.armageddon.yonetici.data.Clouds
import com.armageddon.yonetici.data.Protocol
import com.armageddon.yonetici.data.Server
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** WebDAV ile bağlanan bulutlar; yalnız sorulan alanlar değişir. */
enum class Dav(val label: String) { NEXTCLOUD("Nextcloud"), YANDEX("Yandex Disk"), PCLOUD("pCloud"), OTHER("WebDAV");
    companion object { fun of(s: Server) = when { s.host == Clouds.YANDEX -> YANDEX; s.host in Clouds.PCLOUD -> PCLOUD; "/remote.php" in s.host -> NEXTCLOUD; else -> OTHER } }
}

/** Neyin ekleneceği sorulur: bulut hizmetleri, sonra bilgisayar ve sunucular. */
@Composable
fun AddBox(offered: List<Protocol>, onClose: () -> Unit, onLogin: (Protocol) -> Unit, onDav: (Dav) -> Unit, picker: (() -> Unit)? = null, onServer: () -> Unit) = Box2(stringResource(R.string.add_account), onClose, {}) {
    @Composable fun row(title: String, sub: String?, server: Boolean = false, go: () -> Unit) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onClose(); go() }.heightIn(min = 54.dp).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (server) Icons.Outlined.Dns else Icons.Outlined.Cloud, null, Modifier.padding(end = 16.dp).size(24.dp), tint = ak.blueText)
        Column(Modifier.weight(1f)) { Text(title, color = ak.text, fontSize = 17.sp, lineHeight = 22.sp); if (sub != null) Text(sub, color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp) }
    }
    // Uygulama Google'a kaydedilene kadar Drive, telefondaki Drive uygulaması üzerinden kullanılır.
    if (picker != null && Protocol.GDRIVE !in offered) row(Protocol.GDRIVE.label, stringResource(R.string.drive_by_app)) { picker() }
    offered.forEach { p -> row(p.label, if (p == Protocol.GDRIVE) stringResource(R.string.cloud_drive_sub) else null) { onLogin(p) } }
    row(Dav.NEXTCLOUD.label, null) { onDav(Dav.NEXTCLOUD) }
    row(Dav.YANDEX.label, null) { onDav(Dav.YANDEX) }
    row(Dav.PCLOUD.label, stringResource(R.string.cloud_pcloud_sub)) { onDav(Dav.PCLOUD) }
    row(stringResource(R.string.cloud_other), "WebDAV") { onDav(Dav.OTHER) }
    row(stringResource(R.string.add_pc), "SMB, FTP, FTPS", true, onServer)
}

/** Bilgiler kaydedilmeden önce gerçekten bağlanılıp denenir. */
@Composable
fun DavBox(vm: Vm, kind: Dav, old: Server?, onClose: () -> Unit, onDone: (Server) -> Unit) {
    var host by remember { mutableStateOf(old?.host?.removeSuffix("/remote.php/webdav").orEmpty()) }; var user by remember { mutableStateOf(old?.user.orEmpty()) }; var pass by remember { mutableStateOf(old?.password.orEmpty()) }; var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    val ask = kind == Dav.NEXTCLOUD || kind == Dav.OTHER; val ready = user.isNotBlank() && pass.isNotEmpty() && (!ask || host.trim().length > 3) && !busy
    fun go() {
        busy = true; error = null
        scope.launch {
            val hosts = when (kind) { Dav.YANDEX -> listOf(Clouds.YANDEX); Dav.PCLOUD -> Clouds.PCLOUD; else -> listOf(Clouds.davAddress(host, kind == Dav.NEXTCLOUD)) }
            val label = name.trim().ifEmpty { if (kind == Dav.OTHER) Uri.parse(hosts[0]).host ?: kind.label else kind.label }
            withContext(Dispatchers.IO) {
                runCatching {
                    // pCloud'un Avrupa ve Amerika sunucuları ayrıdır; hesabın hangisinde olduğu denenerek bulunur.
                    var last: Throwable? = null
                    val h = hosts.firstOrNull { x -> try { vm.app.clouds.open(Server(name = label, protocol = Protocol.WEBDAV, host = x, port = 443, path = "/", user = user.trim(), password = pass)).use { it.list("/") }; true } catch (e: AuthException) { last = e; false } } ?: throw last!!
                    if (old != null) old.copy(name = label, host = h, user = user.trim(), password = pass).also { vm.app.servers.save(it) } else vm.app.clouds.add(Protocol.WEBDAV, user.trim(), pass, h, label)
                }
            }.onSuccess { onClose(); onDone(it) }.onFailure { busy = false; error = vm.ops.errorText(it) }
        }
    }
    Box2(kind.label, onClose, { MainBtn(stringResource(R.string.connect), { go() }, enabled = ready) }, keep = true) {
        Text(stringResource(when (kind) { Dav.NEXTCLOUD -> R.string.help_nextcloud; Dav.YANDEX -> R.string.help_yandex; Dav.PCLOUD -> R.string.help_pcloud; Dav.OTHER -> R.string.help_webdav }), Modifier.padding(bottom = 8.dp), fontSize = 14.sp, lineHeight = 20.sp)
        @Composable fun field(v: String, l: Int, type: KeyboardType, secret: Boolean = false, set: (String) -> Unit) = OutlinedTextField(v, set, Modifier.fillMaxWidth().tvEdit().padding(vertical = 3.dp), enabled = !busy, label = { Text(stringResource(l)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false, imeAction = if (if (ask) l == R.string.server_name else secret) ImeAction.Done else ImeAction.Next), keyboardActions = KeyboardActions(onDone = { if (ready) go() }), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
        if (ask) field(host, if (kind == Dav.NEXTCLOUD) R.string.dav_address else R.string.dav_address_full, KeyboardType.Uri) { host = it }
        field(user, if (ask) R.string.user else R.string.mail, KeyboardType.Email) { user = it }
        field(pass, if (kind == Dav.PCLOUD || kind == Dav.OTHER) R.string.password else R.string.app_password, KeyboardType.Password, true) { pass = it }
        if (ask) field(name, R.string.server_name, KeyboardType.Text) { name = it }
        if (ask && host.trim().startsWith("http://", true)) Text(stringResource(R.string.http_warning), Modifier.padding(vertical = 4.dp), fontSize = 14.sp)
        if (busy) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.padding(end = 12.dp).size(20.dp), strokeWidth = 2.dp); Text(stringResource(R.string.connecting), fontSize = 15.sp) }
        error?.let { Text(it, Modifier.padding(top = 8.dp), color = Danger, fontSize = 15.sp, lineHeight = 21.sp) }
    }
}

/** Girişi başlatır. Google'da telefonun hesap seçicisi, diğerlerinde tarayıcı, TV'de kod kullanılır. */
@Composable
fun rememberCloudLogin(vm: Vm, onDone: (Server) -> Unit): (Protocol) -> Unit {
    val c = LocalContext.current; val clouds = vm.app.clouds; val tv = LocalTv.current; var mail by remember { mutableStateOf("") }
    val noBrowser = stringResource(R.string.no_browser); val fail = { t: Throwable? -> vm.ops.say(vm.ops.errorText(t ?: java.io.IOException("Google"))) }
    val scope = rememberCoroutineScope()
    // Hesabı Play hizmetleri sorduysa e-posta Drive'dan öğrenilir.
    val saved = { r: com.google.android.gms.auth.api.identity.AuthorizationResult -> if (!clouds.allowed(r)) vm.ops.say(vm.app.loc.getString(R.string.drive_not_allowed)) else if (mail.isNotEmpty()) onDone(clouds.add(Protocol.GDRIVE, mail, "")) else { scope.launch { withContext(Dispatchers.IO) { runCatching { clouds.googleMail(r.accessToken!!) } }.onSuccess { onDone(clouds.add(Protocol.GDRIVE, it, "")) }.onFailure { fail(it) } }; Unit } }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) runCatching { Identity.getAuthorizationClient(c).getAuthorizationResultFromIntent(r.data) }.onSuccess { saved(it) }.onFailure { fail(clouds.trouble(it)) }
    }
    val ask = { Identity.getAuthorizationClient(c).authorize(clouds.googleRequest(mail)).addOnSuccessListener { a ->
        if (!a.hasResolution()) saved(a) else runCatching { consent.launch(IntentSenderRequest.Builder(a.pendingIntent!!.intentSender).build()) }.onFailure { fail(it) }
    }.addOnFailureListener { fail(clouds.trouble(it)) }; Unit }
    // Hesap seçicisi olmayan cihazda (bazı TV'ler) hesabı izin ekranı sorar.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        mail = r.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) ?: return@rememberLauncherForActivityResult
        ask()
    }
    val state by clouds.state.collectAsState()
    LaunchedEffect(state) { when (val s = state) { is Clouds.State.Done -> { clouds.stop(); onDone(s.server) }; is Clouds.State.Failed -> { clouds.stop(); fail(s.why) }; else -> {} } }
    LoginBox(state) { clouds.stop() }
    return { p ->
        if (p == Protocol.GDRIVE) runCatching { pick.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)) }.onFailure { mail = ""; ask() }
        else if (tv && clouds.byCode(p)) clouds.beginCode(p)
        else runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, clouds.begin(p)).addCategory(Intent.CATEGORY_BROWSABLE)) }.onFailure { vm.ops.say(noBrowser) }
    }
}

@Composable
fun LoginBox(s: Clouds.State, onClose: () -> Unit) {
    if (s is Clouds.State.Working) Box2(stringResource(R.string.connecting), onClose, {}, keep = true) { CircularProgressIndicator(Modifier.padding(8.dp).size(28.dp), strokeWidth = 3.dp) }
    if (s is Clouds.State.Code) Box2(stringResource(R.string.code_title), onClose, {}, keep = true) {
        Text(stringResource(R.string.code_how), fontSize = 16.sp, lineHeight = 22.sp)
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            QrBox(s.url, 150.dp)
            Column(Modifier.padding(start = 20.dp)) { Text(s.url.removePrefix("https://"), color = ak.blueText, fontSize = 17.sp, lineHeight = 23.sp); Text(s.code, Modifier.padding(top = 10.dp), color = ak.text, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}
