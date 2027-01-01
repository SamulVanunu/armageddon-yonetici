package com.armageddon.yonetici.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.FolderGrants
import com.armageddon.yonetici.data.FolderGrants.Entry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Never translate a document grant into a raw file path. Only read through the provider. */
@Composable
internal fun RestrictedFolder(vm: Vm, relative: String, volumeId: String, exit: () -> Unit) {
    var advanced by remember { mutableStateOf("") }
    if (advanced == "shizuku") {
        ShizukuFolder(relative, onWireless = { advanced = "wireless" }) { advanced = "" }
        return
    }
    if (advanced == "wireless") {
        WirelessFolder(relative) { advanced = "" }
        return
    }
    val context = LocalContext.current
    val cr = context.contentResolver
    val picker = rememberDocPicker(vm)
    val scope = rememberCoroutineScope()
    val prefs by vm.prefs.state.collectAsState()
    var stack by remember { mutableStateOf(emptyList<Entry>()) }
    val current = stack.lastOrNull()
    var refresh by remember { mutableIntStateOf(0) }
    var message by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<Entry?>(null) }
    val back: () -> Unit = { if (stack.isEmpty()) exit() else stack = stack.dropLast(1) }
    BackHandler(onBack = back)

    // Package-install permission is an explicit Android setting, relevant to the
    // existing APK install feature and (on supported devices) expansion-file access.
    // Never request it for Android/data or launch Settings automatically.
    fun installerAllowed(): Boolean = Build.VERSION.SDK_INT >= 26 &&
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    var installerGranted by remember { mutableStateOf(installerAllowed()) }
    val installerSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        installerGranted = installerAllowed()
        if (installerGranted) {
            message = 0
            refresh++
            vm.ops.version.value++
        }
    }

    val select = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            val folder = withContext(Dispatchers.IO) {
                runCatching { FolderGrants.rememberRead(cr, tree, volumeId, relative) }.getOrNull()
            }
            if (folder == null) message = R.string.restricted_wrong_folder
            else {
                message = 0
                stack = listOf(folder)
                refresh++
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(current?.name ?: relative, back)
        key(current, refresh, prefs.showHidden) {
            var rows by remember { mutableStateOf<List<Entry>?>(null) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        if (current == null) FolderGrants.saved(cr, volumeId, relative)
                        else FolderGrants.children(cr, current, prefs.showHidden)
                    }
                }
                failed = result.isFailure
                rows = result.getOrDefault(emptyList())
            }
            LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current == null) item { Text(stringResource(R.string.restricted_notice), color = ak.text) }
                when {
                    rows == null -> item { CircularProgressIndicator() }
                    failed -> item { Text(stringResource(R.string.restricted_expired), color = ak.text) }
                    current != null && rows.isNullOrEmpty() -> item {
                        Text(stringResource(R.string.restricted_empty), color = ak.dim)
                    }
                    current == null && !rows.isNullOrEmpty() -> item {
                        Text(stringResource(R.string.restricted_saved), color = ak.dim)
                    }
                }
                items(rows.orEmpty(), key = { it.uri.toString() }) { entry ->
                    OutlinedButton(onClick = {
                        if (entry.directory) stack = stack + entry else pending = entry
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).tvRing()) {
                        Icon(if (entry.directory) Icons.Outlined.FolderOpen else Icons.Outlined.ContentCopy,
                            if (entry.directory) null else stringResource(R.string.copy), tint = ak.blueText)
                        Spacer(Modifier.width(12.dp))
                        Text(entry.name, Modifier.weight(1f), color = ak.text)
                    }
                }
                if (current == null) {
                    item {
                        MainBtn(stringResource(R.string.restricted_select), {
                            message = 0
                            runCatching { select.launch(null) }.onFailure { message = R.string.restricted_missing }
                        })
                    }
                    if (volumeId == "primary") item {
                        OutlinedButton(onClick = { advanced = "shizuku" }, modifier = Modifier.tvRing()) {
                            Text(stringResource(R.string.shizuku_access))
                        }
                    }
                    if (volumeId == "primary" && Build.VERSION.SDK_INT >= 30) item {
                        OutlinedButton(onClick = { advanced = "wireless" }, modifier = Modifier.tvRing()) {
                            Text(stringResource(R.string.wireless_access))
                        }
                    }
                    if (showObbInstallerOption(relative, Build.VERSION.SDK_INT, installerGranted)) {
                        item {
                            Text(stringResource(R.string.obb_installer_explanation), color = ak.dim)
                        }
                        item {
                            OutlinedButton(onClick = {
                                runCatching {
                                    installerSettings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + context.packageName)))
                                }.onFailure { message = R.string.obb_installer_unavailable }
                            }, modifier = Modifier.tvRing()) {
                                Text(stringResource(R.string.obb_installer_permission))
                            }
                        }
                    }
                    if (message != 0) item { Text(stringResource(message, relative), color = ak.text) }
                    item {
                        OutlinedButton(onClick = {
                            val uri = DocumentsContract.buildDocumentUri(FolderGrants.AUTHORITY, "$volumeId:$relative")
                            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
                            val opened = listOf("com.google.android.documentsui", "com.android.documentsui").any { pkg ->
                                runCatching { context.startActivity(Intent(view).setPackage(pkg)) }.isSuccess
                            }
                            message = if (opened) 0 else R.string.restricted_missing
                        }, modifier = Modifier.tvRing()) { Text(stringResource(R.string.restricted_open)) }
                    }
                    if (picker != null) item {
                        OutlinedButton(onClick = picker.get, modifier = Modifier.tvRing()) {
                            Text(stringResource(R.string.restricted_import))
                        }
                    }
                    item { Text(stringResource(R.string.restricted_usb), color = ak.dim) }
                }
                item {
                    TextBtn(stringResource(R.string.refresh), {
                        message = 0
                        refresh++
                        if (current == null) vm.ops.version.value++
                    })
                }
            }
        }
    }
    pending?.let { file ->
        Box2(stringResource(R.string.restricted_copy), { pending = null }, {
            MainBtn(stringResource(R.string.copy), { pending = null; vm.fetchPicked(listOf(file.uri)) })
        }) { Text(file.name) }
    }
}

/** Offer the settings action only for OBB when the existing installer permission is missing. */
internal fun showObbInstallerOption(relative: String, sdk: Int, installerGranted: Boolean) =
    sdk >= 30 && !installerGranted &&
        (relative == "Android/obb" || relative.startsWith("Android/obb/"))
