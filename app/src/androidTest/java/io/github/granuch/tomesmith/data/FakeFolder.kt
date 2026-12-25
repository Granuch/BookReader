package io.github.granuch.tomesmith.data

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** A book folder in memory. */
class FakeFolder : BookFolder {
    val files = LinkedHashMap<String, Pair<FolderFile, ByteArray>>()
    var opened = 0
    var broken = false

    /** Files that are there, but not in the list. */
    var unlisted = emptySet<String>()

    /** The files can be read, but not deleted. */
    var locked = false

    fun put(id: String, name: String, text: String, modifiedAt: Long = 1, path: String = "") = put(id, name, text.toByteArray(), modifiedAt, path)

    fun put(id: String, name: String, data: ByteArray, modifiedAt: Long = 1, path: String = "") {
        files[id] = FolderFile(id, path, name, data.size.toLong(), modifiedAt) to data
    }

    override fun list(): List<FolderFile> = if (broken) throw IOException("No access") else files.filterKeys { it !in unlisted }.values.map { it.first }

    override fun delete(documentId: String) {
        if (broken || locked || files.remove(documentId) == null) throw IOException("Not deleted")
    }

    override fun open(documentId: String): InputStream {
        val file = files[documentId] ?: throw FileNotFoundException("No such file")
        opened++
        return file.second.inputStream()
    }
}
