package ru.potracheno.adapter.out

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import kotlinx.coroutines.*
import ru.potracheno.expenses.application.*
import java.io.IOException
import java.io.OutputStream
import java.time.YearMonth

class AndroidDocuments(private val resolver: ContentResolver) : Documents {
    private fun displayName(uri: Uri): String = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
        null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: throw IOException()

    override suspend fun read(reference: String) = withContext(Dispatchers.IO) {
        val uri = Uri.parse(reference)
        var name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?.takeIf { it.isNotBlank() } ?: "Недоступный документ"
        try {
            name = displayName(uri)
            if (!name.endsWith(".txt", ignoreCase = true)) CheckedFile(name, errors = listOf("Нужен файл TXT"))
            else (resolver.openInputStream(uri) ?: throw IOException()).use { MonthlyText.read(name, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CheckedFile(name, errors = listOf("Не удалось прочитать файл. Проверьте доступ"))
        }
    }

    override fun filename(month: YearMonth) = MonthlyText.filename(month)

    override suspend fun contents(folder: String) = withContext(Dispatchers.IO) {
        val tree = Uri.parse(folder)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE)
        val result = mutableMapOf<String, String>()
        (resolver.query(children, columns, null, null, null) ?: throw IOException()).use {
            if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) throw IOException()
            while (it.moveToNext()) {
                val name = it.getString(0)
                // Папки и неоднозначные имена нельзя перезаписывать.
                result[name] = if (name in result || it.getString(2) == Document.MIME_TYPE_DIR) ""
                    else DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(1)).toString()
            }
        }
        result.toMap()
    }

    override suspend fun write(folder: String, data: MonthlyFile, existing: String?) = withContext(Dispatchers.IO) {
        val name = filename(data.month)
        val bytes = MonthlyText.format(data).toByteArray()
        val tree = Uri.parse(folder)
        check(existing != "" && contents(folder)[name] == existing)
        val target = if (existing != null) Uri.parse(existing) else {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            DocumentsContract.createDocument(resolver, parent, "text/plain", name) ?: throw IOException()
        }
        check(displayName(target) == name)
        writeDocument(resolver.openOutputStream(target, "wt"), bytes)
    }
}

internal fun writeDocument(stream: OutputStream?, content: ByteArray) {
    (stream ?: throw IOException()).use { it.write(content) }
}
