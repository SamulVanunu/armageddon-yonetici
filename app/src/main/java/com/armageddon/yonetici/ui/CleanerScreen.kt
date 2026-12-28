package com.armageddon.yonetici.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.cleanup.EmptyFolderCleaner
import com.armageddon.yonetici.data.VolumeType
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun CleanerScreen(vm: Vm, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("cleaner", 0) }
    var excluded by remember { mutableStateOf(prefs.getStringSet("excluded", null).orEmpty().toSet()) }
    LaunchedEffect(vm) { vm.watchVolumes() }
    val volumes = vm.volumes.filter { it.type != VolumeType.USB }
    var root by remember { mutableStateOf(vm.internalRoot) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var stop by remember { mutableStateOf(AtomicBoolean()) }
    var report by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<File>()) }
    val selected = remember { mutableStateMapOf<File, Boolean>() }
    var confirm by remember { mutableStateOf(false) }
    fun reset() { found = emptyList(); selected.clear(); report = "" }
    fun exclude(paths: Set<String>) {
        excluded = paths
        prefs.edit().putStringSet("excluded", paths).apply()
        reset()
    }
    fun runTask(delete: Boolean) {
        if (busy) return
        val targets = selected.keys.toSet()
        val skip = excluded.map(::File).toSet()
        val dir = File(root)
        val flag = AtomicBoolean()
        stop = flag
        busy = true
        reset()
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val cleaner = EmptyFolderCleaner(dir, skip)
                    val cancelled = { flag.get() || !isActive }
                    if (dir.listFiles() == null) throw java.io.IOException()
                    if (delete) {
                        val outcome = cleaner.removeSelected(targets, cancelled) { folder ->
                            // Pass one absolute argument without a shell. rmdir cannot unlink files.
                            !cancelled() && folder.canonicalFile == folder &&
                                ProcessBuilder("/system/bin/rmdir", folder.path).redirectErrorStream(true)
                                    .start().run {
                                        inputStream.use { it.readBytes() }
                                        waitFor() == 0
                                    }
                        }
                        emptyList<File>() to context.getString(R.string.clean_result, outcome.removed.size, outcome.skipped.size)
                    } else {
                        val files = cleaner.scan(cancelled)
                        files to context.getString(R.string.clean_count, files.size)
                    }
                }
                found = result.first
                report = if (flag.get()) context.getString(R.string.clean_stopped) + (if (delete) " " + result.second else "") else result.second
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                report = context.getString(R.string.clean_fail)
            } finally {
                busy = false
                if (delete) vm.ops.version.value++
            }
        }
    }
    DisposableEffect(Unit) { onDispose { stop.set(true) } }
    BackHandler { if (busy) stop.set(true) else close() }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        TopBar(stringResource(R.string.clean_title), { if (busy) stop.set(true) else close() })
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(onClick = { stop.set(true) }) { Text(stringResource(R.string.cancel)) }
        } else {
            if (found.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = {
                    if (selected.size == found.size) selected.clear() else found.forEach { selected[it] = true }
                }) { Text(stringResource(if (selected.size == found.size) R.string.clean_none else R.string.select_all)) }
                Button(enabled = selected.isNotEmpty(), onClick = { confirm = true }) {
                    Text(stringResource(R.string.delete) + " (" + selected.size + ")")
                }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(volumes) { volume ->
                    OutlinedButton(onClick = { root = volume.root; reset() }, modifier = Modifier.fillMaxWidth().tvRing()) {
                        Text((if (root == volume.root) "✓ " else "") + volumeName(volume) + " · " + volume.root)
                    }
                }
                item {
                    Button(onClick = { runTask(false) }, enabled = volumes.any { it.root == root }, modifier = Modifier.fillMaxWidth().tvRing()) {
                        Text(stringResource(R.string.clean_scan))
                    }
                    Text(report, color = ak.text)
                }
                items(excluded.toList()) { path ->
                    TextButton(onClick = { exclude(excluded - path) }) { Text(stringResource(R.string.clean_restore, path)) }
                }
                items(found, key = { it.path }) { file ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val checked = selected.containsKey(file)
                        Row(Modifier.weight(1f).tvRing().toggleable(checked) {
                            if (it) selected[file] = true else selected.remove(file)
                        }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, null)
                            Text(file.path, color = ak.text)
                        }
                        TextButton(onClick = { exclude(excluded + file.path) }) { Text(stringResource(R.string.clean_exclude)) }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.clean_confirm, selected.size)) },
        text = { Text(stringResource(R.string.clean_warning)) },
        confirmButton = { TextButton(onClick = { confirm = false; runTask(true) }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
    )
}
