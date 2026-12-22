package io.github.granuch.tomesmith.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class BackupFile(val documentId: String, val name: String)

/** The folder for backups. All functions throw [IOException] when the folder does not cooperate. */
interface BackupFolder {
    fun list(): List<BackupFile>

    fun create(name: String): BackupFile

    fun write(file: BackupFile): OutputStream

    fun read(file: BackupFile): InputStream

    fun rename(file: BackupFile, name: String): BackupFile

    fun delete(file: BackupFile)
}

class SafBackupFolder(private val resolver: ContentResolver, private val tree: Uri) : BackupFolder {
    private val root = DocumentsContract.getTreeDocumentId(tree)

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    /** Providers report problems with all kinds of runtime exceptions, or with null. */
    private fun <T : Any> request(action: () -> T?): T = try {
        action()
    } catch (e: RuntimeException) {
        throw IOException("The backup folder failed", e)
    } ?: throw IOException("The backup folder gave no answer")

    override fun list(): List<BackupFile> = request {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), columns, null, null, null)?.use {
            val files = ArrayList<BackupFile>()
            while (it.moveToNext()) files += BackupFile(it.getString(0), it.getString(1) ?: continue)
            files
        }
    }

    // A neutral type, because the provider would otherwise add an extension of its own.
    override fun create(name: String): BackupFile =
        request { DocumentsContract.createDocument(resolver, uri(root), "application/octet-stream", name) }.toFile(name)

    override fun write(file: BackupFile): OutputStream = request { resolver.openOutputStream(uri(file.documentId), "w") }

    override fun read(file: BackupFile): InputStream = request { resolver.openInputStream(uri(file.documentId)) }

    override fun rename(file: BackupFile, name: String): BackupFile =
        request { DocumentsContract.renameDocument(resolver, uri(file.documentId), name) }.toFile(name)

    override fun delete(file: BackupFile) {
        if (!request { DocumentsContract.deleteDocument(resolver, uri(file.documentId)) }) throw IOException("Cannot delete a file")
    }

    private fun Uri.toFile(name: String) = BackupFile(DocumentsContract.getDocumentId(this), name)
}
