package com.bookreader.app.data

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import java.io.IOException
import java.io.InputStream

data class FolderFile(val documentId: String, val path: String, val name: String, val size: Long, val modifiedAt: Long)

/** The folder with the user's books. It is only ever read. */
interface BookFolder {
    /** Lists all files with subfolders, or throws [IOException] when any part of the folder cannot be read. */
    fun list(): List<FolderFile>

    fun open(documentId: String): InputStream
}

/**
 * Queries the documents provider directly. `DocumentFile` would send several requests for every
 * single file, which takes minutes in a large folder.
 */
class SafBookFolder(private val resolver: ContentResolver, private val tree: Uri) : BookFolder {
    override fun list(): List<FolderFile> {
        val files = ArrayList<FolderFile>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to ""))
        val seen = HashSet<String>()
        while (folders.isNotEmpty()) {
            val (id, path) = folders.removeFirst()
            if (!seen.add(id)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val cursor = try {
                resolver.query(children, COLUMNS, null, null, null)
            } catch (e: RuntimeException) {
                // Revoked access and a missing folder arrive as different runtime exceptions.
                throw IOException("Cannot read the folder", e)
            } ?: throw IOException("Cannot read the folder")
            cursor.use {
                while (it.moveToNext()) {
                    val name = it.getString(1) ?: continue
                    if (it.getString(2) == Document.MIME_TYPE_DIR) {
                        if (!name.startsWith('.')) folders += it.getString(0) to if (path.isEmpty()) name else "$path/$name"
                    } else {
                        files += FolderFile(it.getString(0), path, name, it.getLong(3), it.getLong(4))
                    }
                }
            }
        }
        return files
    }

    override fun open(documentId: String): InputStream = try {
        resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, documentId))
    } catch (e: RuntimeException) {
        // Access revoked in the middle of a scan must not mark the book as damaged.
        throw IOException("Cannot open the file", e)
    } ?: throw IOException("Cannot open the file")

    private companion object {
        val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
    }
}

/** Android's permission to read a folder, which survives restarts until the user revokes it. */
interface FolderAccess {
    /** Keeps the access that the folder picker has just given. */
    fun keep(folder: String)

    fun release(folder: String)

    fun has(folder: String): Boolean

    fun open(folder: String): BookFolder
}

class SafFolderAccess(private val resolver: ContentResolver) : FolderAccess {
    override fun keep(folder: String) = resolver.takePersistableUriPermission(folder.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)

    override fun release(folder: String) {
        if (has(folder)) resolver.releasePersistableUriPermission(folder.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    override fun has(folder: String): Boolean = resolver.persistedUriPermissions.any { it.uri == folder.toUri() && it.isReadPermission }

    override fun open(folder: String): BookFolder = SafBookFolder(resolver, folder.toUri())
}

/** The folder as the user knows it, for example "Books/Classics". */
fun folderName(folder: String): String {
    val id = DocumentsContract.getTreeDocumentId(folder.toUri())
    return id.substringAfter(':').ifEmpty { id.removeSuffix(":") }
}
