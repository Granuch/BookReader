package io.github.granuch.tomesmith.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Hands a file to another app. [make] writes it into an empty folder and returns it together with its type. It stays
 * there until the next one, because nobody tells when it was read. [failed] is what the user is told when [make] throws an [IOException].
 */
internal suspend fun shareFile(context: Context, @StringRes failed: Int, make: (folder: File) -> Pair<File, String>) {
    val (address, type) = try {
        withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "shared")
            folder.deleteRecursively()
            if (!folder.mkdirs()) throw IOException("Cannot make a folder")
            val (file, type) = make(folder)
            FileProvider.getUriForFile(context, "${context.packageName}.shared", file) to type
        }
    } catch (e: IOException) {
        Log.w("SharedFiles", "The file cannot be shared", e)
        return Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
    }
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Without this the preview of the chooser may not read the file.
    send.clipData = ClipData.newRawUri(null, address)
    context.startActivity(Intent.createChooser(send, null))
}
