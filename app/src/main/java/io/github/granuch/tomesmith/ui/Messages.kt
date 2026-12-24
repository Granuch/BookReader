package io.github.granuch.tomesmith.ui

import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.BookError

/** The string resource that explains the error to the user. */
val BookError.message: Int
    get() = when (this) {
        BookError.DAMAGED -> R.string.error_damaged
        BookError.PROTECTED -> R.string.error_protected
        BookError.EMPTY -> R.string.error_empty
        BookError.TOO_LARGE -> R.string.error_too_large
        BookError.LOCKED -> R.string.password_title
    }
