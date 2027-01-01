package com.armageddon.yonetici.ui

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.shizuku.IRestrictedAccess
import com.armageddon.yonetici.shizuku.RestrictedAccessService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import kotlin.coroutines.coroutineContext

/** The screen is opened explicitly; no background binding or permission request. */
@Composable
internal fun ShizukuFolder(relative: String, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf(relative) }
    var service by remember { mutableStateOf<IRestrictedAccess?>(null) }
    var status by remember { mutableIntStateOf(R.string.shizuku_ready) }
    var refresh by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<String>?>(null) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var copying by remember { mutableStateOf(false) }
    var bound by remember { mutableStateOf(false) }
    val args = remember {
        Shizuku.UserServiceArgs(ComponentName(context.packageName, RestrictedAccessService::class.java.name))
            .daemon(false).processNameSuffix("shared_access").tag("shared-access-v1").version(1)
    }
    val back = {
        if (!copying) {
            if (path == relative) close() else path = path.substringBeforeLast('/')
        }
    }
    BackHandler(onBack = back)
    val connection = remember {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = IRestrictedAccess.Stub.asInterface(binder)
                status = if (service != null) R.string.shizuku_connected else R.string.shizuku_error
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
                rows = null
                status = R.string.shizuku_stopped
            }
        }
    }
    fun connect() {
        status = R.string.shizuku_connecting
        runCatching {
            if (!Shizuku.pingBinder() || Shizuku.getVersion() < 13) {
                status = R.string.shizuku_stopped
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                Shizuku.bindUserService(args, connection)
                bound = true
            } else if (Shizuku.shouldShowRequestPermissionRationale()) {
                status = R.string.shizuku_denied
            } else {
                Shizuku.requestPermission(7819)
            }
        }.onFailure { status = R.string.shizuku_error }
    }
    DisposableEffect(Unit) {
        val permission = Shizuku.OnRequestPermissionResultListener { request, result ->
            if (request == 7819) {
                if (result == PackageManager.PERMISSION_GRANTED) connect()
                else status = R.string.shizuku_denied
            }
        }
        val dead = Shizuku.OnBinderDeadListener {
            service = null
            rows = null
            status = R.string.shizuku_stopped
        }
        Shizuku.addRequestPermissionResultListener(permission)
        Shizuku.addBinderDeadListener(dead)
        onDispose {
            Shizuku.removeRequestPermissionResultListener(permission)
            Shizuku.removeBinderDeadListener(dead)
            runCatching { if (bound && Shizuku.pingBinder()) Shizuku.unbindUserService(args, connection, true) }
        }
    }
    LaunchedEffect(status) {
        if (status == R.string.shizuku_connecting) {
            delay(30000)
            if (service == null) status = R.string.shizuku_error
        }
    }
    LaunchedEffect(service, path, refresh) {
        rows = null
        val api = service ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            runCatching {
                check(Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED)
                api.list(path).toList()
            }
        }
        rows = result.getOrNull()
        status = if (result.isSuccess) R.string.shizuku_connected else R.string.shizuku_error
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val source = chosen
        chosen = null
        val api = service
        if (uri != null && source != null && api != null) scope.launch {
            copying = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    check(Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED)
                    ParcelFileDescriptor.AutoCloseInputStream(api.openRead(source)).use { input ->
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                            }
                        } ?: error("Destination unavailable")
                    }
                }
            }
            copying = false
            status = if (result.isSuccess) R.string.shizuku_copied else R.string.shizuku_copy_error
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(path, back)
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text(stringResource(R.string.shizuku_explanation), color = ak.dim) }
            item { Text(stringResource(status), color = ak.text) }
            if (service == null) item { MainBtn(stringResource(R.string.shizuku_connect), { connect() }, enabled = status != R.string.shizuku_connecting) }
            else {
                item { TextBtn(stringResource(R.string.refresh), { refresh++ }) }
                if (rows == null && status == R.string.shizuku_connected) item { CircularProgressIndicator() }
                if (rows?.isEmpty() == true) item { Text(stringResource(R.string.restricted_empty), color = ak.dim) }
                items(rows.orEmpty(), key = { it }) { entry ->
                    val name = entry.drop(1)
                    OutlinedButton(enabled = !copying, onClick = {
                        if (entry.startsWith("D")) path = "$path/$name"
                        else {
                            chosen = "$path/$name"
                            runCatching { export.launch(name) }.onFailure {
                                chosen = null
                                status = R.string.shizuku_copy_error
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth().tvRing()) {
                        Text(if (entry.startsWith("D")) "📁 $name" else name)
                    }
                }
            }
            if (copying) item { CircularProgressIndicator() }
        }
    }
}
