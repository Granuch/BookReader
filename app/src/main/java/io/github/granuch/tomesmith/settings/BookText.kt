package io.github.granuch.tomesmith.settings

/**
 * What the user has set for one book only. Null means that the book follows the settings for all books, also when
 * those change later. Everything that belongs to the hand and not to the book, like the sliding of pages, has no
 * place here.
 */
data class BookText(
    val font: TextFont? = null,
    val size: Int? = null,
    val lineHeight: Int? = null,
    val margin: Int? = null,
    val paragraphGap: Int? = null,
    val indent: Int? = null,
    val thickness: Int? = null,
    val letterSpacing: Int? = null,
    val justify: Boolean? = null,
    val hyphens: Boolean? = null,
    val theme: PageTheme? = null,
    val scroll: Boolean? = null,
    val cropMargins: Boolean? = null,
    val scrollPages: Boolean? = null,
    val rotation: PageRotation? = null,
) {
    fun over(all: TextSettings) = all.copy(
        font = font ?: all.font,
        size = size ?: all.size,
        lineHeight = lineHeight ?: all.lineHeight,
        margin = margin ?: all.margin,
        paragraphGap = paragraphGap ?: all.paragraphGap,
        indent = indent ?: all.indent,
        thickness = thickness ?: all.thickness,
        letterSpacing = letterSpacing ?: all.letterSpacing,
        justify = justify ?: all.justify,
        hyphens = hyphens ?: all.hyphens,
        theme = theme ?: all.theme,
        scroll = scroll ?: all.scroll,
        cropMargins = cropMargins ?: all.cropMargins,
        scrollPages = scrollPages ?: all.scrollPages,
        rotation = rotation ?: all.rotation,
    ).valid()

    /** Takes over what is different in [after]. What was set for this book before stays set. */
    fun changed(before: TextSettings, after: TextSettings) = BookText(
        font = after.font.takeIf { it != before.font } ?: font,
        size = after.size.takeIf { it != before.size } ?: size,
        lineHeight = after.lineHeight.takeIf { it != before.lineHeight } ?: lineHeight,
        margin = after.margin.takeIf { it != before.margin } ?: margin,
        paragraphGap = after.paragraphGap.takeIf { it != before.paragraphGap } ?: paragraphGap,
        indent = after.indent.takeIf { it != before.indent } ?: indent,
        thickness = after.thickness.takeIf { it != before.thickness } ?: thickness,
        letterSpacing = after.letterSpacing.takeIf { it != before.letterSpacing } ?: letterSpacing,
        justify = after.justify.takeIf { it != before.justify } ?: justify,
        hyphens = after.hyphens.takeIf { it != before.hyphens } ?: hyphens,
        theme = after.theme.takeIf { it != before.theme } ?: theme,
        scroll = after.scroll.takeIf { it != before.scroll } ?: scroll,
        cropMargins = after.cropMargins.takeIf { it != before.cropMargins } ?: cropMargins,
        scrollPages = after.scrollPages.takeIf { it != before.scrollPages } ?: scrollPages,
        rotation = after.rotation.takeIf { it != before.rotation } ?: rotation,
    )

    companion object {
        /** The part of a change in [after] that is meant for all books, although one has settings of its own. */
        fun shared(all: TextSettings, before: TextSettings, after: TextSettings) = all.copy(
            ownFont = after.ownFont,
            animation = if (after.animation != before.animation) after.animation else all.animation,
            volumeKeys = if (after.volumeKeys != before.volumeKeys) after.volumeKeys else all.volumeKeys,
            warmth = if (after.warmth != before.warmth) after.warmth else all.warmth,
        )
    }
}
