package com.armageddon.yonetici.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.PdfVector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Text is processed locally; results contain only page indices and disappear with the dialog. */
@Composable
internal fun PdfSearchDialog(source: File, onPage: (Int) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var query by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<PdfVector.SearchResult?>(null) }
    var failure by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        val q = query ?: return@LaunchedEffect
        busy = true; failure = null; result = null
        try { result = withContext(Dispatchers.IO) { PdfVector.search(context.applicationContext, source, q) } }
        catch (e: CancellationException) { throw e }
        catch (_: PdfVector.UnsupportedDocument) { failure = R.string.pdf_vector_unsupported }
        catch (_: PdfVector.Limit) { failure = R.string.pdf_vector_limit }
        catch (_: Exception) { failure = R.string.pdf_search_failed }
        finally { busy = false }
    }
    AlertDialog(onDismissRequest = onClose,
        title = { Text(stringResource(R.string.pdf_search)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.pdf_search_explainer), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(input, { input = it.take(PdfVector.QUERY_LENGTH); query = null; result = null; failure = null },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                    label = { Text(stringResource(R.string.pdf_search_query)) })
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                failure?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                result?.let { found ->
                    if (!found.complete) Text(stringResource(R.string.pdf_search_partial, found.scanned, found.total), color = MaterialTheme.colorScheme.error)
                    if (found.pages.isEmpty()) Text(stringResource(if (!found.hasText && found.complete) R.string.pdf_search_no_text else R.string.pdf_search_no_match))
                    else {
                        Text(stringResource(R.string.pdf_search_count, found.pages.size))
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(found.pages, key = { it }) { page ->
                                OutlinedButton(onClick = { onPage(page) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.page_n, page + 1))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { query = input.trim() }, enabled = !busy && input.isNotBlank() && query != input.trim()) { Text(stringResource(R.string.pdf_search)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.pdf_close)) } })
}
