package io.github.granuch.tomesmith.book

/** A part of a page, in the unit of [FixedPages.size]. */
class LinkArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** How far a point is away; 0 inside. */
    fun distance(x: Float, y: Float): Float = maxOf(left - x, x - right, top - y, y - bottom, 0f)
}

/** Words or a picture on a page that lead to another [page], counted from 0, or to an [address] outside of the book. */
class PageLink(val areas: List<LinkArea>, val page: Int? = null, val address: String? = null)

/** The link under a finger, or the nearest one that is not farther away than [reach]. */
fun List<PageLink>.linkAt(x: Float, y: Float, reach: Float): PageLink? =
    mapNotNull { link -> link.areas.minOfOrNull { it.distance(x, y) }?.let { link to it } }.filter { it.second <= reach }.minByOrNull { it.second }?.first

/**
 * The address of a link as it can be shown and opened, or null when it is not for a browser or a mail app: a file
 * must not start anything else on the phone. Signs that cannot be seen are written out, because with them an address
 * can look like another one.
 */
internal fun webAddress(raw: String): String? {
    val address = raw.trim()
    val scheme = address.substringBefore(':', "").lowercase()
    if (scheme !in SCHEMES || address.length > MAX_ADDRESS) return null
    val rest = address.substring(scheme.length + 1)
    if (scheme != "mailto" && !(rest.startsWith("//") && rest.length > 2 && rest[2] != '/') || rest.isEmpty()) return null
    return "$scheme:" + buildString {
        rest.codePoints().forEach { sign ->
            if (Character.isWhitespace(sign) || Character.isSpaceChar(sign) || Character.isISOControl(sign) || Character.getType(sign) == Character.FORMAT.toInt()) {
                String(Character.toChars(sign)).toByteArray().forEach { append("%%%02X".format(it)) }
            } else {
                appendCodePoint(sign)
            }
        }
    }
}

private val SCHEMES = setOf("http", "https", "mailto")

/** Longer than what any browser takes well. */
private const val MAX_ADDRESS = 8_000
