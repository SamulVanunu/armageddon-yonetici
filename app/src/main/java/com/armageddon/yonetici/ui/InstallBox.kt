package com.armageddon.yonetici.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun InstallBox(vm: Vm, file: File, close: () -> Unit) = key(file) {
    val context = LocalContext.current
    val result by produceState<Result<ApkPreview?>?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { previewApk(vm.app, file) } }
    }
    val app = result?.getOrNull()
    val single = extOf(file.name) == "apk"
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var reportError by remember { mutableStateOf(false) }
    val reportFailed = stringResource(R.string.apk_report_failed)
    val noBrowser = stringResource(R.string.apk_report_no_browser)
    Box2(stringResource(R.string.install_apk), close, {
        MainBtn(stringResource(R.string.install), {
            close()
            if (!single) vm.install(file)
            else if (!openExternal(context, file.path)) vm.ops.say(context.getString(R.string.no_app))
        }, enabled = result != null && (!single || app != null) && !checking)
    }) {
        when {
            result == null -> Text(stringResource(R.string.calculating))
            app == null -> Text(stringResource(if (single) R.string.install_unreadable else R.string.no_preview))
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    app.icon?.let { Image(it, null, Modifier.size(48.dp)); Spacer(Modifier.width(12.dp)) }
                    Column {
                        Text(app.label, color = ak.text, fontSize = 18.sp)
                        Text(app.pkg, fontSize = 13.sp)
                    }
                }
                val status = when (app.upgrade) {
                    Upgrade.NEW -> R.string.apk_new
                    Upgrade.NEWER -> R.string.apk_update
                    Upgrade.SAME -> R.string.apk_same
                    Upgrade.OLDER -> R.string.apk_old
                    Upgrade.UNKNOWN -> R.string.apk_unknown
                }
                app.installed?.let { Line(stringResource(R.string.apk_current), it) }
                Line(stringResource(R.string.apk_incoming), app.incoming)
                Text(stringResource(status), color = if (app.upgrade == Upgrade.OLDER) Danger else ak.blueText)
                if (app.differentSigner) Text(stringResource(R.string.apk_sign), color = Danger)
            }
        }
        Text(file.name + "  ·  " + size(file.length()), Modifier.padding(top = 12.dp), fontSize = 14.sp)
        if (single && app != null) {
            Text(stringResource(R.string.apk_report_title), Modifier.padding(top = 12.dp), color = ak.blueText, fontSize = 15.sp)
            Text(stringResource(R.string.apk_report_notice), Modifier.padding(top = 4.dp), fontSize = 13.sp, lineHeight = 18.sp)
            if (checking) Text(stringResource(R.string.calculating), Modifier.padding(top = 8.dp))
            else TextBtn(stringResource(R.string.apk_report_open), {
                checking = true
                reportError = false
                scope.launch {
                    try {
                        val link = withContext(Dispatchers.IO) {
                            val jobContext = coroutineContext
                            val hash = FileChecksum.sha256(file) { jobContext.ensureActive() }
                            requireNotNull(ApkReport.reportUrl(hash))
                        }
                        // Opening an existing report is an explicit separate user action; no upload or API key.
                        val opened = runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))
                                .addCategory(android.content.Intent.CATEGORY_BROWSABLE))
                        }.isSuccess
                        if (!opened) vm.ops.say(noBrowser)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { reportError = true; vm.ops.say(reportFailed) }
                    finally { checking = false }
                }
            })
            if (reportError) Text(reportFailed, color = Danger, fontSize = 13.sp)
        }
        Text(stringResource(R.string.apk_confirm), Modifier.padding(top = 6.dp), fontSize = 14.sp)
    }
}

@Composable
internal fun PackageDetails(pkg: String, close: () -> Unit) {
    val pm = LocalContext.current.packageManager
    val result by produceState<Result<android.content.pm.PackageInfo>?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            runCatching { pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS) }
        }
    }
    val info = result?.getOrNull()
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val date = remember(locale) { java.text.DateFormat.getDateTimeInstance(2, 3, locale) }
    Box2(stringResource(R.string.details), close, { MainBtn(stringResource(R.string.ok), close) }, false) {
        Text(pkg, color = ak.text)
        if (info == null) Text(stringResource(if (result == null) R.string.calculating else R.string.details_unavailable))
        else {
            Line(stringResource(R.string.first_install), date.format(info.firstInstallTime))
            Line(stringResource(R.string.last_update_date), date.format(info.lastUpdateTime))
            Line(stringResource(R.string.app_perms), info.requestedPermissions.orEmpty().sorted().joinToString("\n")
                .ifBlank { stringResource(R.string.no_app_perms) })
        }
    }
}
