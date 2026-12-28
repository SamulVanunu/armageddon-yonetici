package com.armageddon.yonetici.ui

import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R

/** Delegates browsing to the system. No tree grant, privileged process or wireless debugging. */
@Composable
internal fun RestrictedFolder(vm: Vm, relative: String, volumeId: String) {
    val context = LocalContext.current
    val picker = rememberDocPicker(vm)
    var unavailable by remember(relative, volumeId) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar(relative, { vm.back() })
        Text(stringResource(R.string.restricted_notice), color = ak.text)
        OutlinedButton(onClick = {
            val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "$volumeId:$relative")
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
            unavailable = listOf("com.google.android.documentsui", "com.android.documentsui").none { pkg ->
                try {
                    context.startActivity(Intent(view).setPackage(pkg))
                    true
                } catch (_: android.content.ActivityNotFoundException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
        }) { Text(stringResource(R.string.restricted_open)) }
        if (picker != null) {
            OutlinedButton(onClick = picker.get) { Text(stringResource(R.string.restricted_import)) }
        }
        if (unavailable) Text(stringResource(R.string.restricted_missing), color = ak.text)
        Text(stringResource(R.string.restricted_usb), color = ak.dim)
        OutlinedButton(onClick = { vm.ops.version.value++ }) { Text(stringResource(R.string.refresh)) }
    }
}
