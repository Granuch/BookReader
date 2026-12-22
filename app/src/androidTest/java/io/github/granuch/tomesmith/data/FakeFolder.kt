package io.github.granuch.tomesmith.data

import java.io.IOException
import java.io.InputStream

/** A book folder in memory. */
class FakeFolder : BookFolder {
    val files = LinkedHashMap<String, Pair<FolderFile, ByteArray>>()
    var opened = 0
    var broken = false

    /** The files can be read, but not deleted. */
    var locked = false

    fun put(id: String, name: String, text: String, modifiedAt: Long = 1, path: String = "") = put(id, name, text.toByteArray(), modifiedAt, path)

    fun put(id: String, name: String, data: ByteArray, modifiedAt: Long = 1, path: String = "") {
        files[id] = FolderFile(id, path, name, data.size.toLong(), modifiedAt) to data
    }

    override fun list(): List<FolderFile> = if (broken) throw IOException("No access") else files.values.map { it.first }

    override fun delete(documentId: String) {
        if (broken || locked || files.remove(documentId) == null) throw IOException("Not deleted")
    }

    override fun open(documentId: String): InputStream {
        opened++
        return files.getValue(documentId).second.inputStream()
    }
}
