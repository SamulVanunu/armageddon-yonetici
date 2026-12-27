package com.armageddon.yonetici.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.mimeOf
import java.io.File

/** Yalnız gerçekten açılabilen belgeler; indirilemeyen Google belgeleri seçilemez. */
private class GetMany : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>) = super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
}
private class NewDoc : ActivityResultContract<File, Uri?>() {
    override fun createIntent(context: Context, input: File) = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mimeOf(input.name)).putExtra(Intent.EXTRA_TITLE, input.name)
    override fun parseResult(resultCode: Int, intent: Intent?) = intent?.data?.takeIf { resultCode == android.app.Activity.RESULT_OK }
}

/** [get] telefondaki diğer bulut uygulamalarından dosya alır, [put] oraya kaydeder. */
class DocPicker(val get: () -> Unit, val put: (List<File>) -> Unit)

/** Android'in dosya seçicisi olmayan cihazda (çoğu TV) null döner. */
@Composable
fun rememberDocPicker(vm: Vm): DocPicker? {
    val c = LocalContext.current
    var queue by remember { mutableStateOf<List<File>>(emptyList()) }
    val get = rememberLauncherForActivityResult(GetMany()) { if (it.isNotEmpty()) vm.fetchPicked(it) }
    val ask = remember { arrayOfNulls<(File) -> Unit>(1) }
    val put = rememberLauncherForActivityResult(NewDoc()) { u ->
        val f = queue.firstOrNull(); if (u == null || f == null) { queue = emptyList(); return@rememberLauncherForActivityResult }
        vm.sendPicked(f, u); queue = queue.drop(1); queue.firstOrNull()?.let { ask[0]!!(it) }
    }
    val fail = { queue = emptyList(); vm.ops.say(vm.app.loc.getString(R.string.no_app)) }
    ask[0] = { f -> runCatching { put.launch(f) }.onFailure { fail() } }
    val there = remember { Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").resolveActivity(c.packageManager)?.let { "Stub" !in it.className } ?: false }
    return if (!there) null else remember { DocPicker({ runCatching { get.launch(arrayOf("*/*")) }.onFailure { fail() } }) { l -> queue = l; l.firstOrNull()?.let { ask[0]!!(it) } } }
}
