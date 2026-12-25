package io.github.granuch.tomesmith.settings

/** The files are in `assets/fonts`. [css] is the name of a family that Android itself has. */
enum class TextFont(val title: String, val css: String?, val regular: String? = null, val bold: String? = null, val italic: String? = null, val boldItalic: String? = null) {
    NOTO_SERIF("Noto Serif", "serif"),

    // One file with every weight.
    LITERATA("Literata", null, "literata.ttf", "literata.ttf", "literata_italic.ttf", "literata_italic.ttf"),
    PT_SERIF("PT Serif", null, "pt_serif.ttf", "pt_serif_bold.ttf", "pt_serif_italic.ttf", "pt_serif_bold_italic.ttf"),
    PT_SANS("PT Sans", null, "pt_sans.ttf", "pt_sans_bold.ttf", "pt_sans_italic.ttf", "pt_sans_bold_italic.ttf"),

    /** The file that the user has added; see [TextSettings.ownFont]. */
    OWN("", null),
}

/** Colors of the page. [APP] follows the theme of the rest of the app. */
enum class PageTheme { APP, LIGHT, PAPER, GREY, BLACK }

/** How the screen is held while a book is open. [PHONE] leaves it to the phone. */
enum class PageRotation { PHONE, UPRIGHT, SIDEWAYS }

/** [file] is a name in the font folder of the app, [title] is what the user has called it. */
data class OwnFont(val file: String, val title: String)

/** How the text of books looks. Sizes are in CSS pixels, which are as large as dp. */
data class TextSettings(
    val font: TextFont = TextFont.NOTO_SERIF,
    val ownFont: OwnFont? = null,
    val size: Int = 19,
    /** In percent of the font size. */
    val lineHeight: Int = 150,
    val margin: Int = 24,
    /** The space between two paragraphs and before the first line of one, in percent of the font size. */
    val paragraphGap: Int = 0,
    val indent: Int = 150,
    /** How much thicker the letters are than the font draws them, in steps. */
    val thickness: Int = 0,
    /** Additional space between letters, in hundredths of the font size. */
    val letterSpacing: Int = 0,
    val justify: Boolean = true,
    val hyphens: Boolean = true,
    val theme: PageTheme = PageTheme.APP,
    val animation: Boolean = true,
    /** An experiment: one long text instead of pages. */
    val scroll: Boolean = false,
    /** The volume keys turn pages while a book is open. */
    val volumeKeys: Boolean = false,
    /** The empty margins of a PDF are cut off, so that its letters are larger. */
    val cropMargins: Boolean = true,
    /** The pages of a PDF follow one another in a long strip. */
    val scrollPages: Boolean = false,
    /** How much blue is taken out of the page and its menus. */
    val warmth: Int = 0,
    val rotation: PageRotation = PageRotation.PHONE,
) {
    /** Keeps every value in a range where a page still holds a few lines. */
    fun valid() = copy(
        font = if (font == TextFont.OWN && ownFont == null) TextFont.NOTO_SERIF else font,
        size = size.coerceIn(SIZES),
        lineHeight = lineHeight.coerceIn(LINE_HEIGHTS),
        margin = margin.coerceIn(MARGINS),
        paragraphGap = paragraphGap.coerceIn(PARAGRAPH_GAPS),
        indent = indent.coerceIn(INDENTS),
        thickness = thickness.coerceIn(THICKNESSES),
        letterSpacing = letterSpacing.coerceIn(LETTER_SPACINGS),
        warmth = warmth.coerceIn(WARMTHS),
    )

    companion object {
        val SIZES = 12..40
        val LINE_HEIGHTS = 100..220
        val MARGINS = 8..64
        val PARAGRAPH_GAPS = 0..150
        val INDENTS = 0..300
        val THICKNESSES = 0..5
        val LETTER_SPACINGS = 0..10
        val WARMTHS = 0..10
    }
}
