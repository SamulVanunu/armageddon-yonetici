package com.armageddon.yonetici.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.yonetici.BuildConfig
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.ReleaseHistory

/** Only auto-open on an idle, unlocked home screen, once per installed TEST release. */
@Composable
internal fun WhatsNew(vm: Vm, idle: Boolean) {
    if (!BuildConfig.TEST_CHANNEL) return
    val prefs = remember { vm.app.getSharedPreferences("release_history", 0) }
    var lastSeen by remember { mutableStateOf(prefs.getInt("last_seen_code", 0)) }
    if (!idle || !ReleaseHistory.shouldShow(true, BuildConfig.VERSION_CODE, lastSeen)) return
    val close: () -> Unit = {
        lastSeen = maxOf(lastSeen, BuildConfig.VERSION_CODE)
        prefs.edit().putInt("last_seen_code", lastSeen).apply()
    }
    ReleaseHistoryBox(close, latestOnly = true)
}

@Composable
internal fun ReleaseHistoryBox(close: () -> Unit, latestOnly: Boolean = false) {
    val notes = ReleaseHistory.entries(BuildConfig.TEST_CHANNEL, BuildConfig.VERSION_CODE)
        .let { if (latestOnly) it.take(1) else it }
    Box2(stringResource(if (latestOnly) R.string.whats_new else R.string.release_history),
        close, { MainBtn(stringResource(R.string.ok), close) }, cancel = false) {
        Text(stringResource(R.string.history_channel_notice), color = ak.dim, fontSize = 13.sp, lineHeight = 18.sp)
        if (notes.isEmpty()) Text(stringResource(R.string.history_empty), Modifier.padding(top = 12.dp))
        notes.forEach { note ->
            Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("v" + note.version, color = ak.blueText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (note.code == BuildConfig.VERSION_CODE)
                        Text(stringResource(R.string.history_installed), color = ak.dim, fontSize = 12.sp)
                    note.changes.forEach { change ->
                        Row(Modifier.fillMaxWidth()) {
                            Text("•", Modifier.padding(end = 8.dp), color = ak.blueText)
                            Text(stringResource(change), Modifier.weight(1f), color = ak.text, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }
            }
        }
    }
}
