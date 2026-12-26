package io.github.granuch.tomesmith.update

import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A line of what is new, without the signs of Markdown. */
sealed interface NewsLine {
    val text: String

    /** Before the news of every version, when there are several. */
    data class Version(override val text: String) : NewsLine

    data class Heading(override val text: String) : NewsLine

    data class Point(override val text: String) : NewsLine

    data class Paragraph(override val text: String) : NewsLine
}

/** The lines of a release, or of one version in CHANGELOG.md. How to install it comes below a line of its own and is left out. */
internal fun newsIn(markdown: String): List<NewsLine> = markdown.lineSequence().map { it.trim() }.takeWhile { it != "---" }.mapNotNull { line ->
    val text = line.trimStart('#', '-', '*').trim().replace("`", "").replace("**", "")
    when {
        text.isEmpty() || line.startsWith("<") -> null
        line.startsWith("#") -> NewsLine.Heading(text)
        line.startsWith("- ") || line.startsWith("* ") -> NewsLine.Point(text)
        else -> NewsLine.Paragraph(text)
    }
}.toList()

private const val SECTION = "## ["

/**
 * What [changelog] says about [own] and, when several were left out, about all versions after [seen]. A build that is
 * tried before its release has no section of its own and shows what is waiting for one.
 */
internal fun newsSince(changelog: String, own: AppVersion, seen: AppVersion?): List<NewsLine> {
    val sections = ("\n" + changelog.replace("\r\n", "\n")).split("\n$SECTION").drop(1).map { it.substringBefore(']') to it.substringAfter('\n', "") }
    val released = sections.mapNotNull { (name, text) -> AppVersion.of(name)?.let { it to text } }
    val waiting = sections.filter { (name, _) -> name == "Unreleased" && released.none { it.first == own } }.map { newsIn(it.second) }
    val news = released.filter { (version, _) -> if (seen == null) version == own else version > seen && version <= own }
    if (waiting.size + news.size < 2) return waiting.flatten() + news.flatMap { newsIn(it.second) }
    return waiting.flatMap { listOf(NewsLine.Version(own.toString())) + it } + news.flatMap { (version, text) -> listOf(NewsLine.Version(version.toString())) + newsIn(text) }
}

/** What the app has to say when it is opened for the first time after an update. */
sealed interface Greeting {
    data class News(val version: AppVersion, val lines: List<NewsLine>) : Greeting

    /** Android ended the app to install [version], but the old one is still there. */
    data class NotInstalled(val version: AppVersion) : Greeting
}

/** Says once what is new, after an update and not after the first installation. Needs no internet. */
class Greeter(
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    /** The version of this app, as Android knows it. */
    installed: String,
    /** Whether another version was there before this one. */
    private val updated: Boolean,
    private val changelog: () -> String,
) {
    private val own = AppVersion.of(installed)
    private val _greeting = MutableStateFlow<Greeting?>(null)
    val greeting: StateFlow<Greeting?> = _greeting.asStateFlow()
    private var begun = false

    /** The user is there. Android also starts the app without them, and then nobody would see it. */
    fun begin() {
        if (begun || own == null) return
        begun = true
        scope.launch {
            val expected = settings.expectedVersion.first()?.let(AppVersion::of)
            if (expected != null) settings.setExpectedVersion(null)
            val seen = settings.seenVersion.first()?.let(AppVersion::of)
            if (seen != own) settings.setSeenVersion(own.toString())
            _greeting.value = when {
                expected != null && expected > own -> Greeting.NotInstalled(expected)
                seen == own || seen == null && !updated -> null
                else -> withContext(Dispatchers.IO) { newsSince(changelog(), own, seen) }.takeIf { it.isNotEmpty() }?.let { Greeting.News(own, it) }
            }
        }
    }

    fun close() {
        _greeting.value = null
    }
}
