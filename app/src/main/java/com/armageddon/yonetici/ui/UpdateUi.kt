package com.armageddon.yonetici.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.BuildConfig
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.Release
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ana sayfadaki "yeni sürüm hazır" kartı. Kapatılırsa o sürüm için bir daha çıkmaz. */
@Composable
fun UpdateCard(vm: Vm, modifier: Modifier = Modifier) {
    val u = vm.app.updater; val r by u.latest.collectAsState(); val x = r ?: return
    var gone by remember(x.version) { mutableStateOf(u.hidden == x.version) }
    if (gone || !u.allowed) return
    UpdateRow(x.version, modifier, { vm.updateOpen = true }) { u.hidden = x.version; gone = true }
}
@Composable
fun UpdateRow(version: String, modifier: Modifier, onOpen: () -> Unit, onHide: () -> Unit) = Card(modifier.fillMaxWidth(), onOpen) {
    Row(Modifier.padding(start = 18.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.SystemUpdateAlt, null, Modifier.size(24.dp), tint = ak.blueText)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) { Text(stringResource(R.string.update_ready, version), fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.update_tap), color = ak.dim, fontSize = 14.sp) }
        if (!LocalTv.current) Ic(Icons.Rounded.Close, stringResource(R.string.later), onHide, ak.dim)
    }
}

@Composable
fun UpdateBox(vm: Vm) {
    val u = vm.app.updater; val r by u.latest.collectAsState(); val p by u.progress.collectAsState(); val scope = rememberCoroutineScope()
    val x = r; if (!vm.updateOpen || x == null || !u.allowed) return
    UpdateDialog(x, p, { vm.updateOpen = false }) {
        // Yalnız uygulamanın kendi anahtarıyla imzalı dosya kurma ekranına gider.
        scope.launch { runCatching { withContext(Dispatchers.IO) { u.fetch(x) } }.onSuccess { i -> vm.updateOpen = false; runCatching { vm.app.startActivity(i) }.onFailure { vm.ops.say(vm.ops.errorText(it)) } }.onFailure { vm.ops.say(vm.ops.errorText(it)) } }
    }
}
@Composable
fun UpdateDialog(x: Release, progress: Int, onClose: () -> Unit, onGo: () -> Unit) {
    val tr = LocalConfiguration.current.locales[0].language == "tr"
    Box2(stringResource(R.string.update_ready, x.version), onClose, { MainBtn(if (progress < 0) stringResource(R.string.update_go) else stringResource(R.string.percent, progress), onGo, enabled = progress < 0) }) {
        x.notes(tr).forEach { n -> Row(Modifier.padding(vertical = 4.dp)) { Text("•", Modifier.padding(end = 10.dp), color = ak.blueText, fontSize = 16.sp); Text(n, color = ak.text, fontSize = 16.sp, lineHeight = 22.sp) } }
        Text(stringResource(R.string.update_from, BuildConfig.VERSION_NAME, size(x.size)), Modifier.padding(top = 12.dp), fontSize = 14.sp, lineHeight = 20.sp)
        if (progress >= 0) Bar(progress / 100f, Modifier.fillMaxWidth().padding(top = 14.dp), 7.dp)
    }
}
