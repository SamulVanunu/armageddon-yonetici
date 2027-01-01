package com.armageddon.yonetici.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R

internal val tvDefaults get() = allShortcuts.filterNot {
    it.label in listOf(R.string.videos, R.string.apks, R.string.network, R.string.near_short)
}

internal fun homeItems(ids: List<String>, tv: Boolean): List<Shortcut> {
    val options = if (tv) tvDefaults else allShortcuts
    return ids.distinct().mapNotNull { id -> options.find { it.id == id } }
        .ifEmpty { if (tv) options else quick + listOf("pdf_tools", "dual_pane", "operation_history").mapNotNull { id -> allShortcuts.find { it.id == id } } }
}

@Composable
internal fun HomeEditor(vm: Vm, close: () -> Unit) {
    val tv = LocalTv.current
    val initial = remember { vm.prefs.value }
    var picked by remember { mutableStateOf(homeItems(if (tv) initial.tvOrder else initial.homeOrder, tv)) }
    var recent by remember { mutableStateOf(if (tv) initial.showVideos else initial.showRecents) }
    fun move(index: Int, offset: Int) {
        picked = picked.toMutableList().apply { add(index + offset, removeAt(index)) }
    }
    Box2(stringResource(R.string.custom_home), close, {
        MainBtn(stringResource(R.string.save), {
            val ids = picked.map { it.id }
            vm.prefs.update {
                if (tv) it.copy(tvOrder = ids, showVideos = recent)
                else it.copy(homeOrder = ids, showRecents = recent)
            }
            close()
        }, enabled = picked.isNotEmpty())
    }, keep = true) {
        Text(stringResource(R.string.custom_hint))
        val options = if (tv) tvDefaults else allShortcuts
        (picked + (options - picked.toSet())).forEach { entry ->
            key(entry.id) {
                val index = picked.indexOf(entry)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).tvRing().clickable {
                        picked = if (index >= 0) picked - entry else picked + entry
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(index >= 0, null, Modifier.padding(8.dp))
                        Text(stringResource(entry.label), color = ak.text)
                    }
                    if (index >= 0) {
                        Ic(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.earlier), { move(index, -1) }, enabled = index > 0)
                        Ic(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.move_down_home), { move(index, 1) }, enabled = index < picked.lastIndex)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().tvRing().clickable { recent = !recent }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(recent, null, Modifier.padding(8.dp))
            Text(stringResource(if (tv) R.string.home_videos else R.string.home_recent), color = ak.text)
        }
        TextBtn(stringResource(R.string.home_restore), { picked = homeItems(emptyList(), tv); recent = true })
    }
}
