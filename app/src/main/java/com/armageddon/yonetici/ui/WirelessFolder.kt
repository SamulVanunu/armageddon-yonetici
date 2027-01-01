package com.armageddon.yonetici.ui

import android.content.Intent
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.wireless.LocalSync
import com.armageddon.yonetici.wireless.WirelessSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import java.io.IOException

/** Explicit, local-only pairing. No launch of an ADB daemon or activation of system settings. */
@Composable
internal fun WirelessFolder(relative: String, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user = Process.myUid() / 100000
    var session by remember { mutableStateOf<WirelessSession?>(null) }
    var paired by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var path by remember { mutableStateOf(relative) }
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var status by remember { mutableIntStateOf(R.string.wireless_ready) }
    var rows by remember { mutableStateOf<List<LocalSync.Entry>?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    fun disconnect() {
        val old = session
        session = null
        paired = false
        connected = false
        rows = null
        pairCode = ""
        pairPort = ""
        connectPort = ""
        status = R.string.wireless_ready
        if (old != null) Thread { old.close() }.start()
    }

    val back = {
        if (!busy) {
            if (path == relative) close() else path = path.substringBeforeLast('/')
        }
    }
    BackHandler(onBack = back)
    DisposableEffect(Unit) {
        onDispose {
            val old = session
            session = null
            if (old != null) Thread { old.close() }.start()
        }
    }

    fun pair() {
        val port = LocalSync.port(pairPort) ?: return
        val code = pairCode
        if (!LocalSync.code(code) || busy) return
        pairCode = ""
        busy = true
        status = R.string.wireless_pairing
        scope.launch {
            val result = runCatching {
                withTimeout(30000) {
                    runInterruptible(Dispatchers.IO) {
                        val candidate = WirelessSession()
                        try {
                            candidate.pair(port, code)
                            candidate
                        } catch (e: Throwable) {
                            candidate.close()
                            throw e
                        }
                    }
                }
            }
            busy = false
            session = result.getOrNull()
            paired = session != null
            status = if (paired) R.string.wireless_paired else R.string.wireless_pair_failed
        }
    }

    fun connect() {
        val port = LocalSync.port(connectPort) ?: return
        val active = session ?: return
        if (busy || !paired) return
        busy = true
        status = R.string.wireless_connecting
        scope.launch {
            val result = runCatching {
                withTimeout(20000) { runInterruptible(Dispatchers.IO) { active.connect(port) } }
            }
            busy = false
            connected = result.isSuccess
            status = if (connected) R.string.wireless_connected else R.string.wireless_connect_failed
        }
    }

    LaunchedEffect(connected, path, refresh) {
        val active = session ?: return@LaunchedEffect
        if (!connected) return@LaunchedEffect
        busy = true
        rows = null
        val result = runCatching {
            withTimeout(20000) { runInterruptible(Dispatchers.IO) { active.list(user, path) } }
        }
        busy = false
        rows = result.getOrNull()
        status = if (result.isSuccess) R.string.wireless_connected else R.string.shizuku_folder_unavailable
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val source = selected
        selected = null
        val active = session
        if (uri != null && source != null && active != null && connected) scope.launch {
            busy = true
            status = R.string.wireless_copying
            val result = runCatching {
                runInterruptible(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        active.copy(user, source, output) {
                            if (Thread.currentThread().isInterrupted) throw IOException("Cancelled")
                        }
                    } ?: throw IOException("Destination unavailable")
                }
            }
            busy = false
            status = if (result.isSuccess) R.string.shizuku_copied else R.string.shizuku_copy_error
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(path, back)
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text(stringResource(R.string.wireless_title), style = MaterialTheme.typography.titleLarge, color = ak.text) }
            item { Text(stringResource(status), color = ak.text) }
            if (!paired) {
                item { Text(stringResource(R.string.wireless_steps), color = ak.dim) }
                item {
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                            .onFailure { status = R.string.shizuku_settings_unavailable }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth().tvRing()) {
                        Text(stringResource(R.string.shizuku_wireless_settings))
                    }
                }
                item {
                    OutlinedTextField(value = pairPort, onValueChange = { pairPort = it.filter { c -> c in '0'..'9' }.take(5) },
                        label = { Text(stringResource(R.string.wireless_pair_port)) }, modifier = Modifier.fillMaxWidth(), enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                }
                item {
                    OutlinedTextField(value = pairCode, onValueChange = { pairCode = it.filter { c -> c in '0'..'9' }.take(6) },
                        label = { Text(stringResource(R.string.wireless_pair_code)) }, modifier = Modifier.fillMaxWidth(), enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
                }
                item {
                    MainBtn(stringResource(R.string.wireless_pair), { pair() }, modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && LocalSync.port(pairPort) != null && LocalSync.code(pairCode))
                }
            } else if (!connected) {
                item { Text(stringResource(R.string.wireless_connect_hint), color = ak.dim) }
                item {
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                            .onFailure { status = R.string.shizuku_settings_unavailable }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth().tvRing()) {
                        Text(stringResource(R.string.shizuku_wireless_settings))
                    }
                }
                item {
                    OutlinedTextField(value = connectPort, onValueChange = { connectPort = it.filter { c -> c in '0'..'9' }.take(5) },
                        label = { Text(stringResource(R.string.wireless_connect_port)) }, modifier = Modifier.fillMaxWidth(), enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                }
                item {
                    MainBtn(stringResource(R.string.wireless_connect), { connect() }, modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && LocalSync.port(connectPort) != null && connectPort != pairPort)
                }
            } else {
                item { Text(stringResource(R.string.wireless_read_only), color = ak.dim) }
                item { TextBtn(stringResource(R.string.refresh), { if (!busy) refresh++ }) }
                if (rows?.isEmpty() == true) item { Text(stringResource(R.string.restricted_empty), color = ak.dim) }
                items(rows.orEmpty(), key = { it.name }) { entry ->
                    OutlinedButton(onClick = {
                        if (entry.directory) path = "$path/${entry.name}"
                        else {
                            selected = "$path/${entry.name}"
                            runCatching { save.launch(entry.name) }.onFailure {
                                selected = null
                                status = R.string.shizuku_copy_error
                            }
                        }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth().tvRing()) {
                        Text(if (entry.directory) "📁 ${entry.name}" else entry.name)
                    }
                }
            }
            if (paired && !busy) item {
                OutlinedButton(onClick = { disconnect() }, modifier = Modifier.fillMaxWidth().tvRing()) {
                    Text(stringResource(R.string.wireless_disconnect))
                }
                Text(stringResource(R.string.wireless_forget), color = ak.dim)
            }
            if (busy) item { CircularProgressIndicator() }
        }
    }
}
