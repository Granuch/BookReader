package io.github.granuch.tomesmith.reader

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.BookPictures
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.shareFile
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

/** The pictures of a book on the whole screen, beginning with [first]. The place in the book does not change. */
@Composable
internal fun PictureViewer(pictures: BookPictures, first: String, animation: Boolean, onClose: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(pictures.names.indexOf(first).coerceAtLeast(0)) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val look = PagesLook(colors.background.toArgb(), colors.onBackground.toArgb(), animation)
    val broken = stringResource(R.string.page_broken)
    Column(Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_close, R.string.close, onClose)
            Text(
                text = if (pictures.pageCount > 1) stringResource(R.string.picture_of, index + 1, pictures.pageCount) else "",
                modifier = Modifier.weight(1f),
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            MenuButton(R.drawable.ic_share, R.string.picture_share, { scope.launch { sharePicture(context, pictures, index) } })
        }
        AndroidView(
            factory = {
                FixedPagerView(it).apply {
                    brokenPage = broken
                    onPage = { page, _ -> index = page.start }
                    open(pictures, look, index)
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onRelease = FixedPagerView::release,
            update = { it.restyle(look) },
        )
    }
}

/** Hands a copy of the picture to another app. */
private suspend fun sharePicture(context: Context, pictures: BookPictures, index: Int) = shareFile(context, R.string.picture_not_shared) { folder ->
    val data = pictures.data(index)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, options)
    val type = options.outMimeType ?: throw IOException("Not a picture")
    // The name inside of the book could lead out of the folder.
    File(folder, "picture-${index + 1}.${type.substringAfter('/').replace("jpeg", "jpg")}").apply { writeBytes(data) } to type
}
