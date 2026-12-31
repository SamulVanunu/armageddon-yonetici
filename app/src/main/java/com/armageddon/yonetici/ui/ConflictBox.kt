package com.armageddon.yonetici.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.*
import java.io.File
import java.text.DateFormat

@Composable
internal fun ConflictBox(plan: Dialog.Conflicts, close: () -> Unit, submit: (Map<File, Resolution>) -> Unit) {
    val choices = remember(plan) { mutableStateMapOf<File, Resolution>() }
    val pending = plan.collisions.filterNot { it.source in choices }
    val hit = pending.firstOrNull() ?: return
    val src = hit.source
    var all by remember(src) { mutableStateOf(false) }
    var rename by remember(src) { mutableStateOf(false) }
    fun choose(choice: Resolution) {
        val selected = if (all && choice.newName == null) pending else listOf(hit)
        selected.forEach { choices[it.source] = choice }
        if (choices.size == plan.collisions.size) submit(choices.toMap())
    }
    if (rename) {
        val reserved = plan.files.map { it.name }.toSet() + choices.values.mapNotNull { it.newName }
        NameDialog(stringResource(R.string.rename_copy), src.name, !hit.incoming.directory,
            stringResource(R.string.save), plan.dest, { rename = false }, reserved) { name ->
            rename = false
            if (name != src.name) choose(Resolution(Conflict.KEEP_BOTH, name))
        }
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale) }
    @Composable fun info(f: EntryInfo): String =
        (if (f.directory) stringResource(R.string.type_dir) else size(f.bytes)) + "  ·  " + date.format(f.modified)
    key(src) {
        Box2(stringResource(R.string.conflict_at, choices.size + 1, plan.collisions.size), close, {}) {
            Text(src.name, color = ak.text)
            Text(plan.dest.path, style = MaterialTheme.typography.bodySmall)
            if (hit.same) Text(stringResource(R.string.same_copy), color = ak.blueText)
            else {
                Line(stringResource(if (hit.withinBatch) R.string.batch_conflict else R.string.current_file), info(hit.existing))
                Line(stringResource(R.string.incoming_file), info(hit.incoming))
            }
            if (pending.size > 1) {
                Row(Modifier.fillMaxWidth().tvRing(RoundedCornerShape(10.dp)).clickable { all = !all },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(all, null, Modifier.padding(10.dp))
                    Text(stringResource(R.string.all_conflicts, pending.size))
                }
            }
            MainBtn(stringResource(R.string.keep_both), { choose(Resolution(Conflict.KEEP_BOTH)) }, Modifier.fillMaxWidth())
            TextBtn(stringResource(R.string.skip), { choose(Resolution(Conflict.SKIP)) })
            if (!all) TextBtn(stringResource(R.string.rename_copy), { rename = true })
            if (hit.replaceAllowed && (!all || pending.all {
                    it.replaceAllowed && it.incoming.directory == hit.incoming.directory
                })) {
                TextBtn(stringResource(if (hit.incoming.directory) R.string.merge_replace else R.string.replace),
                    { choose(Resolution(Conflict.REPLACE)) }, Danger)
            }
        }
    }
}
