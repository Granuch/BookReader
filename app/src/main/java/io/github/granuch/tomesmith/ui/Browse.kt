package io.github.granuch.tomesmith.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri

/** Opens an address in the browser, or in the mail app when it is one of a mailbox. */
internal fun browse(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    } catch (e: ActivityNotFoundException) {
        Log.w("Browse", "There is no app for this address", e)
        // The address can still be typed somewhere else.
        Toast.makeText(context, address, Toast.LENGTH_LONG).show()
    }
}
