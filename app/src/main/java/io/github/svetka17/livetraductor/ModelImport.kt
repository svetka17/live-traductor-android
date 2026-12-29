package io.github.svetka17.livetraductor

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream

internal data class ModelInput(val pack: Pack, val open: () -> InputStream)
data class ImportReport(val added: Int, val skipped: Int, val failed: List<Pack>)

// Android download managers append " (1)" before either the last or the compound extension.
// Display names select a candidate only. atomicImport still verifies every byte before installation.
internal fun packForName(name: String): Pack? {
    val clean = name.trim().replace(Regex(""" ?\(\d+\)(?=\.)"""), "")
    return Pack.entries.find { clean.equals(it.filename, ignoreCase = true) }
}

internal fun ContentResolver.selectedModels(files: List<Uri>, tree: Uri?): List<ModelInput> {
    val result = mutableListOf<ModelInput>()
    fun add(name: String?, uri: Uri) {
        val pack = name?.let(::packForName) ?: return
        result += ModelInput(pack) { checkNotNull(openInputStream(uri)) }
    }
    if (tree == null) {
        for (uri in files.distinct()) {
            query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) add(it.getString(0), uri)
            }
        }
    } else {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        checkNotNull(query(children, columns, null, null, null)).use {
            while (it.moveToNext()) {
                if (it.getString(2) != Document.MIME_TYPE_DIR) {
                    add(it.getString(1), DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)))
                }
            }
        }
    }
    return result
}

// Provisioning path for a device prepared over USB. Never scan shared Downloads.
internal fun stagedModels(folder: File): List<ModelInput> = Pack.entries.mapNotNull { pack ->
    val file = File(folder, pack.filename)
    if (file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath()))
        ModelInput(pack) { file.inputStream() } else null
}

internal fun importMissing(inputs: List<ModelInput>, installed: Set<Pack>, checkActive: () -> Unit,
                           install: (Pack, InputStream) -> Unit): ImportReport {
    var added = 0
    var skipped = 0
    val failed = mutableListOf<Pack>()
    for ((pack, copies) in inputs.groupBy { it.pack }) {
        checkActive()
        if (pack in installed) { skipped++; continue }
        val success = copies.any { candidate ->
            checkActive()
            try {
                candidate.open().use { install(pack, it) }
                true
            } catch (e: java.util.concurrent.CancellationException) { throw e }
            catch (e: NoSpace) { throw e }
            catch (_: java.io.IOException) { false }
            catch (_: SecurityException) { false }
        }
        if (success) added++ else failed += pack
    }
    return ImportReport(added, skipped, failed)
}
