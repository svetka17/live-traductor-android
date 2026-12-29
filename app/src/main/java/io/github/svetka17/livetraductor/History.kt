package io.github.svetka17.livetraductor

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File

@Composable internal fun History(archive: Archive, size: Int, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<File>>(emptyList()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }
    var text by remember { mutableStateOf("") }
    fun message(id: Int) = Toast.makeText(context, id, Toast.LENGTH_LONG).show()
    fun back() { if (selected == null) close() else selected = null }
    BackHandler { back() }
    LaunchedEffect(archive) { entries = withContext(Dispatchers.IO) { archive.entries() } }
    val current = entries.find { it.name == selected }
    LaunchedEffect(current) {
        text = ""
        if (current != null) try { text = withContext(Dispatchers.IO) { current.readText() } }
        catch (_: java.io.IOException) { message(R.string.file_error) }
    }
    val picker = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        val name = selected
        if (uri != null && name != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val file = archive.entries().first { it.name == name }
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                }
                message(R.string.exported)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message(R.string.file_error) }
        }
    }
    Column(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Text(stringResource(R.string.history), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (current != null) TextButton({ picker.launch("LiveTraductor-${current.name.substringBefore('-')}.txt") }) {
                Text(stringResource(R.string.export))
            }
        }
        if (current == null) {
            Text(stringResource(R.string.history_note), Modifier.padding(12.dp))
            LazyColumn {
                items(entries, key = { it.name }) { file ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ selected = file.name }, Modifier.weight(1f)) {
                            Text(clockLabel(file.name.substringBefore('-').toLong(), true))
                        }
                        IconButton({ deleting = file }) { Icon(Icons.Default.Delete, stringResource(R.string.remove)) }
                    }
                    HorizontalDivider()
                }
            }
        } else {
            val paragraphs = remember(text) { text.split("\n\n") }
            LazyColumn { items(paragraphs) { line ->
                SelectionContainer { Text(line, Modifier.padding(8.dp), fontSize = size.sp, lineHeight = (size + 6).sp) }
            } }
        }
    }
    deleting?.let { file ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_history)) },
            text = { Text(clockLabel(file.name.substringBefore('-').toLong(), true)) },
            confirmButton = { TextButton({
                deleting = null
                scope.launch {
                    if (withContext(Dispatchers.IO) { file.delete() }) entries = entries - file
                    else message(R.string.file_error)
                }
            }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
