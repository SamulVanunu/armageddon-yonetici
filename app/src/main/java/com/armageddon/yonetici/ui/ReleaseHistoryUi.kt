package com.armageddon.yonetici.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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

/** Only auto-open on an idle, unlocked home screen, once per installed release of either channel. */
@Composable
internal fun WhatsNew(vm: Vm, idle: Boolean) {
    val prefs = remember { vm.app.getSharedPreferences("release_history", 0) }
    var lastSeen by remember { mutableStateOf(prefs.getInt("last_seen_code", 0)) }
    if (!idle || !ReleaseHistory.shouldShow(BuildConfig.TEST_CHANNEL, BuildConfig.VERSION_CODE, lastSeen)) return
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
    val title = stringResource(if (latestOnly) R.string.whats_new else R.string.release_history)
    val body: @Composable ColumnScope.() -> Unit = {
        Text(stringResource(if (BuildConfig.TEST_CHANNEL) R.string.history_channel_notice else R.string.history_stable_notice), color = ak.dim, fontSize = 13.sp, lineHeight = 18.sp)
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
    if (LocalTv.current) {
        BackHandler(onBack = close)
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .68f))
                .pointerInput(Unit) { detectTapGestures { } })
            Surface(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(18.dp)
                .focusProperties { onExit = { cancelFocusChange() } }.focusGroup(),
                shape = RoundedCornerShape(22.dp), color = ak.card, contentColor = ak.text) {
                Column(Modifier.padding(18.dp)) {
                    Text(title, color = ak.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 12.dp))
                    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).tvScroll(scroll).verticalScroll(scroll), content = body)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                        MainBtn(stringResource(R.string.ok), close)
                    }
                }
            }
        }
    } else Box2(title, close, { MainBtn(stringResource(R.string.ok), close) }, cancel = false, body = body)
}
