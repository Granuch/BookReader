package io.github.granuch.tomesmith.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.granuch.tomesmith.MainActivity
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.book.SearchResult
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.settings.TextSettings
import io.github.granuch.tomesmith.stats.Speed
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.PageColors
import io.github.granuch.tomesmith.ui.browse
import io.github.granuch.tomesmith.ui.duration
import io.github.granuch.tomesmith.ui.isDark
import io.github.granuch.tomesmith.ui.message
import io.github.granuch.tomesmith.ui.pageText
import io.github.granuch.tomesmith.ui.pages
import io.github.granuch.tomesmith.ui.shareFile
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is shown over the page. */
private enum class Overlay { NONE, MENU, TEXT, CONTENTS, NOTES, QUOTE, SHARE, EDITOR, LOOK_UP, NOTE, SEARCH, FOUND, GO_TO, LINK, END, PICTURE, AUTO }

/** How long the screen stays on without a page turn. After that the phone's own timeout applies. */
private const val SCREEN_ON_MS = 5 * 60_000L

/** The book was opened at a place where [query] was found: the [nth] one that begins at [start]. */
data class Arrival(val query: String, val start: Int, val nth: Int)

@Composable
fun ReaderScreen(
    state: ReaderState,
    place: Place,
    speed: Speed?,
    look: Look,
    direction: ReadingDirection,
    arrival: Arrival?,
    @StringRes fontError: Int?,
    fonts: FontStore,
    onPage: (Page, Boolean) -> Unit,
    onRest: (Page, Boolean) -> Unit,
    onRead: (Page, Boolean) -> Unit,
    onJump: (Int) -> Unit,
    onJumpBack: () -> Int?,
    onJumpForward: () -> Int?,
    onFailure: () -> Unit,
    onPassword: (String) -> Unit,
    onText: ((TextSettings) -> TextSettings) -> Unit,
    onOwnText: (Boolean) -> Unit,
    onBrightness: (Float?) -> Unit,
    onDirection: (ReadingDirection) -> Unit,
    onChooseFont: () -> Unit,
    notes: BookNotes,
    actions: NoteActions,
    end: EndActions,
    onBack: () -> Unit,
) = PageColors(look.text.theme) {
    BarSigns(isDark(look.text.theme, isSystemInDarkTheme()))
    when (state) {
        ReaderState.Loading -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        is ReaderState.Failed -> Failure(state, onBack)
        is ReaderState.Locked -> PasswordScreen(state, onPassword, onBack)
        is ReaderState.Ready -> OpenedBook(state, place, speed, look, direction, arrival, fontError, fonts, onPage, onRest, onRead, onJump, onJumpBack, onJumpForward, onFailure, onText, onOwnText, onBrightness, onDirection, onChooseFont, notes, actions, end, onBack)
    }
}

@Composable
private fun Failure(state: ReaderState.Failed, onBack: () -> Unit) {
    Column(
        // The page may be dark while the rest of the app is light.
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.open_failed), style = MaterialTheme.typography.headlineMedium)
        val reason = when {
            state.error != null -> state.error.message
            state.engine -> R.string.open_failed_engine
            state.changed -> R.string.open_failed_changed
            else -> R.string.open_failed_file
        }
        Text(stringResource(reason), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ActionButton(stringResource(R.string.back_to_library), onBack, Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun OpenedBook(
    state: ReaderState.Ready,
    place: Place,
    speed: Speed?,
    look: Look,
    direction: ReadingDirection,
    arrival: Arrival?,
    @StringRes fontError: Int?,
    fonts: FontStore,
    onPage: (Page, Boolean) -> Unit,
    onRest: (Page, Boolean) -> Unit,
    onRead: (Page, Boolean) -> Unit,
    onJump: (Int) -> Unit,
    onJumpBack: () -> Int?,
    onJumpForward: () -> Int?,
    onFailure: () -> Unit,
    onText: ((TextSettings) -> TextSettings) -> Unit,
    onOwnText: (Boolean) -> Unit,
    onBrightness: (Float?) -> Unit,
    onDirection: (ReadingDirection) -> Unit,
    onChooseFont: () -> Unit,
    notes: BookNotes,
    actions: NoteActions,
    end: EndActions,
    onBack: () -> Unit,
) {
    val text = look.text
    val rightToLeft = direction == ReadingDirection.RIGHT_TO_LEFT
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    val resolver = LocalContext.current.contentResolver
    val brightness = remember { BrightnessControl(look.brightness, { phoneBrightness(resolver) }, onBrightness) }
    ScreenBrightness(brightness.level)
    HoldRotation(text.rotation)
    /** The name of the footnote that is shown. */
    var note by rememberSaveable { mutableStateOf("") }
    /** The picture that is shown on the whole screen. */
    var picture by rememberSaveable { mutableStateOf("") }
    /** The address of the link that was tapped in a PDF. */
    var address by rememberSaveable { mutableStateOf("") }
    val words = rememberTextFieldState(arrival?.query.orEmpty())
    val query = words.text.toString()
    // A chosen place belongs to the words it was found with.
    var chosenHit by rememberSaveable { mutableIntStateOf(-1) }
    var chosenFor by rememberSaveable { mutableStateOf("") }
    val selectedHit = if (chosenFor == query) chosenHit else -1
    val searched by produceState<SearchResult?>(null, state, query) {
        // Not after every letter of a quickly typed word.
        delay(200)
        if (state.pagesText != null) state.pagesText.find(query).collect { value = it } else value = state.text.find(query)
    }
    val found = searched?.takeIf { it.query == query }
    var pager by remember { mutableStateOf<Pager?>(null) }
    /** The page of a text, whose pages are counted by the view that lays them out. */
    var number by remember { mutableStateOf<PageNumber?>(null) }
    val jump: (Int) -> Unit = { offset ->
        onJump(offset)
        pager?.goTo(offset)
    }
    val jumpBack: () -> Unit = { onJumpBack()?.let { pager?.goTo(it) } }
    val jumpForward: () -> Unit = { onJumpForward()?.let { pager?.goTo(it) } }
    val selectHit: (Int) -> Unit = { i ->
        found?.hits?.getOrNull(i)?.let {
            chosenHit = i
            chosenFor = query
            jump(it.start)
        }
    }
    /** The found place that the book was opened with has still to be marked. */
    var arriving by rememberSaveable { mutableStateOf(arrival != null) }
    LaunchedEffect(found) {
        if (!arriving || arrival == null || found == null) return@LaunchedEffect
        val i = found.hits.indexOfFirst { it.start == arrival.start && it.nth == arrival.nth }
        if (i >= 0 && overlay == Overlay.NONE) {
            chosenHit = i
            chosenFor = query
            overlay = Overlay.FOUND
        }
        // In a PDF the places come one after another.
        if (i >= 0 || found.searched == null) arriving = false
    }
    var selection by remember { mutableStateOf<Selection?>(null) }
    BackHandler(enabled = selection != null) { pager?.clearSelection() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    /** The words that were selected when a panel was opened over them, and their place. */
    var selected by rememberSaveable { mutableStateOf("") }
    var selectedPlace by rememberSaveable(stateSaver = PlaceSaver) { mutableStateOf(QuotePlace(0, 0)) }
    /** The quote that was tapped; null while a new one is made. */
    var quoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    val quote = notes.quotes.find { it.id == quoteId }
    val withSelected: ((QuotePlace, String) -> Unit) -> Unit = { action ->
        selection?.let { now ->
            scope.launch {
                action(now.place, now.words ?: state.text.text(now.range.start, now.range.end))
                pager?.clearSelection()
            }
        }
    }
    val onQuote: (Long) -> Unit = { id ->
        quoteId = id
        overlay = Overlay.QUOTE
    }
    val onSelection: (Selection?) -> Unit = { now ->
        selection = now
        if (now != null) overlay = Overlay.NONE
    }
    /** A tap beside a menu or a panel only closes it. While found places are looked through, the pages go on turning. */
    val closeOverlay: () -> Boolean = { (overlay != Overlay.NONE && overlay != Overlay.FOUND).also { if (it) overlay = Overlay.NONE } }
    BackHandler(enabled = overlay != Overlay.NONE && overlay != Overlay.MENU) {
        // The list that led here may be the one of all books.
        if (overlay == Overlay.FOUND && query == arrival?.query) onBack() else overlay = if (overlay == Overlay.FOUND) Overlay.SEARCH else Overlay.NONE
    }
    FullScreen(barsVisible = overlay == Overlay.MENU || overlay == Overlay.CONTENTS || overlay == Overlay.NOTES || overlay == Overlay.SEARCH)
    KeepScreenOn(place.page)
    var autoPercent by rememberSaveable { mutableIntStateOf(100) }
    if (overlay == Overlay.AUTO) AutoReading(pager, place.page, speed, autoPercent, state.book.pages != null, onStop = { overlay = Overlay.NONE })
    // A panel over the page or selected words come first.
    if (text.volumeKeys && overlay == Overlay.NONE && selection == null) TurnWithVolumeKeys { pager?.turn(it) }
    val bookmarked = hasBookmark(notes.bookmarks, place.page)
    val colors = MaterialTheme.colorScheme
    val style = PageStyle(css(colors.pageText), css(colors.background), css(colors.primary), text, colors.isDark)
    val pageMarks = remember(notes.quotes) { notes.quotes.mapNotNull { quote -> quote.place.letters?.let { PageMark(quote.id, quote.startOffset, it, quote.text, quote.note != null, quote.color) } } }
    val marks = remember(notes.quotes) { notes.quotes.map { QuoteMark(it.id, TextRange(it.startOffset, it.endOffset), it.note != null, it.color) } }
    val latestOnPage by rememberUpdatedState(onPage)
    val latestOnRest by rememberUpdatedState(onRest)
    val latestOnRead by rememberUpdatedState(onRead)
    val latestOnFailure by rememberUpdatedState(onFailure)
    Box(Modifier.fillMaxSize().background(colors.background)) {
        // Only the camera cutout moves the text. The system bars appear over it, so that opening the
        // menu does not lay out the pages again.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            ClockAndBattery(if (place.page == null || state.book.pages != null) null else chapterOf(state, place.offset), bookmarked)
            val pages = state.book.pages
            if (pages != null) {
                val pagesLook = PagesLook(colors.background.toArgb(), colors.pageText.toArgb(), text.animation, rightToLeft, colors.primary.toArgb(), text.cropMargins, colors.isDark)
                val broken = stringResource(R.string.page_broken)
                // The drawings of a comic are pages and nothing else.
                val scrolled = text.scrollPages && !pages.isArt
                key(scrolled) {
                    AndroidView(
                        factory = { context ->
                            val view = if (scrolled) FixedScrollView(context) else FixedPagerView(context)
                            view.apply {
                                this.onPage = { shown, turned -> latestOnPage(shown, turned) }
                                this.onEdgeSlide = brightness::slide
                                brokenPage = broken
                                open(pages, pagesLook, place.offset, PagesMemory(state.book.sizes))
                                pager = this
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onRelease = {
                            // The other view may be there already.
                            if (pager === it) pager = null
                            it.release()
                        },
                        update = {
                            it.onTap = closeOverlay
                            it.onCenterTap = { overlay = Overlay.MENU }
                            it.onQuote = onQuote
                            it.onSelection = onSelection
                            it.onEnd = { overlay = Overlay.END }
                            it.onLink = { link ->
                                overlay = Overlay.NONE
                                // A footnote on the same page is there already.
                                link.page?.let { page -> if (page != place.offset) jump(page) }
                                link.address?.let { target ->
                                    address = target
                                    overlay = Overlay.LINK
                                }
                            }
                            it.onNoWords = {
                                // Nobody expects words to select in a drawing.
                                if (!pages.isArt) Toast.makeText(context, if (pages.hasLetters) R.string.pdf_no_words else R.string.pdf_words_android, Toast.LENGTH_LONG).show()
                            }
                            it.restyle(pagesLook)
                            it.markQuotes(pageMarks)
                            it.markFound(if (overlay == Overlay.FOUND) query else "", if (overlay == Overlay.FOUND) found?.hits?.getOrNull(selectedHit)?.let { hit -> hit.start to hit.nth } else null)
                        },
                    )
                }
            } else key(text.scroll) {
                AndroidView(
                    factory = { context ->
                        val view: BookView = if (text.scroll) {
                            BookScrollView(context).apply {
                                this.onRest = { shown, moved -> latestOnRest(shown, moved) }
                                this.onRead = { piece, moved -> latestOnRead(piece, moved) }
                            }
                        } else {
                            BookPagerView(context).apply { this.onPage = { shown, turned -> latestOnPage(shown, turned) } }
                        }
                        view.apply {
                            this.onFailure = { latestOnFailure() }
                            this.onEdgeSlide = brightness::slide
                            this.onNumber = { number = it }
                            this.fonts = fonts::open
                            open(state.book, style, place.offset)
                            pager = this
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onRelease = {
                        // The other view may be there already.
                        if (pager === it) pager = null
                        it.release()
                    },
                    update = {
                        it.onTap = closeOverlay
                        it.onCenterTap = { overlay = Overlay.MENU }
                        it.onPicture = { held ->
                            picture = held
                            overlay = Overlay.PICTURE
                        }
                        it.onLink = { target ->
                            overlay = Overlay.NONE
                            if (target in state.book.content.notes) {
                                note = target
                                overlay = Overlay.NOTE
                            } else {
                                state.book.content.places[target]?.let(jump)
                            }
                        }
                        it.onQuote = onQuote
                        it.onSelection = onSelection
                        it.onEnd = { overlay = Overlay.END }
                        it.restyle(style)
                        it.markQuotes(marks)
                        it.mark(if (overlay == Overlay.FOUND) found?.hits.orEmpty() else emptyList(), selectedHit)
                    },
                )
            }
            Box {
                Progress(state, place, number, rightToLeft, speed, jumpBack)
                if (overlay == Overlay.FOUND) {
                    FoundBar(
                        selected = selectedHit,
                        count = found?.hits?.size ?: 0,
                        onList = { overlay = Overlay.SEARCH },
                        onSelect = selectHit,
                        onClose = { overlay = Overlay.NONE },
                        modifier = Modifier.matchParentSize(),
                    )
                }
                if (overlay == Overlay.AUTO) AutoBar(autoPercent, { autoPercent = it }, { overlay = Overlay.NONE }, Modifier.matchParentSize())
            }
        }
        selection?.takeIf { it.settled }?.let { now ->
            SelectionBar(
                top = now.below,
                actions = listOf(
                    PanelAction(R.drawable.ic_quote, R.string.quote) { withSelected { place, words -> actions.saveQuote(place, words, null) } },
                    PanelAction(R.drawable.ic_note, R.string.note) {
                        withSelected { place, words ->
                            selected = words
                            selectedPlace = place
                            // The same words may be a quote already.
                            quoteId = notes.quotes.find { it.place == place }?.id
                            overlay = Overlay.EDITOR
                        }
                    },
                    PanelAction(R.drawable.ic_copy, R.string.copy) { withSelected { _, words -> copy(context, words) } },
                    PanelAction(R.drawable.ic_look_up, R.string.look_up) {
                        withSelected { _, words ->
                            selected = words
                            overlay = Overlay.LOOK_UP
                        }
                    },
                    PanelAction(R.drawable.ic_share, R.string.share) {
                        withSelected { place, words ->
                            selected = words
                            // The same words may be a quote already, and then they have a color.
                            quoteId = notes.quotes.find { it.place == place }?.id
                            overlay = Overlay.SHARE
                        }
                    },
                ),
                modifier = Modifier.align(if (now.below) Alignment.TopCenter else Alignment.BottomCenter),
            )
        }
        val ownFont = remember(text.ownFont) { text.ownFont?.let { fonts.ownFile(it.file) } }
        when (overlay) {
            Overlay.NONE, Overlay.FOUND, Overlay.AUTO -> Unit
            Overlay.SEARCH -> SearchPanel(
                words = words,
                result = found,
                selected = selectedHit,
                content = state.book.content,
                page = if (state.book.pages != null) R.string.page_number else null,
                onChoose = {
                    overlay = Overlay.FOUND
                    selectHit(it)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.QUOTE -> quote?.let {
                QuotePanel(
                    quote = it,
                    text = text,
                    ownFont = ownFont,
                    onColor = { color -> actions.setColor(it.id, color) },
                    onNote = { overlay = Overlay.EDITOR },
                    onCopy = {
                        overlay = Overlay.NONE
                        copy(context, it.text)
                    },
                    onShare = {
                        selected = it.text
                        overlay = Overlay.SHARE
                    },
                    onDelete = {
                        overlay = Overlay.NONE
                        actions.removeQuote(it.id)
                    },
                    onClose = { overlay = Overlay.NONE },
                )
            }
            Overlay.SHARE -> SharePanel(
                onText = {
                    overlay = Overlay.NONE
                    share(context, sharedQuote(selected, state.book.title, notes.author))
                },
                onPicture = {
                    overlay = Overlay.NONE
                    if (selected.length > LONGEST_QUOTE_PICTURE) {
                        Toast.makeText(context, R.string.share_picture_too_long, Toast.LENGTH_LONG).show()
                    } else {
                        val book = QuotedBook(notes.bookId, state.book.title, notes.author, notes.cover)
                        scope.launch { shareFile(context, R.string.picture_not_shared) { pictureFile(it, quotePicture(context, selected.trim(), book, quote?.color ?: QuoteColor.BLUE, colors)) } }
                    }
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.EDITOR -> if (quoteId == null || quote != null) {
                NoteEditor(
                    quoted = quote?.text ?: selected,
                    note = quote?.note,
                    onSave = {
                        overlay = Overlay.NONE
                        if (quote != null) actions.setNote(quote.id, it) else actions.saveQuote(selectedPlace, selected, it)
                    },
                    onClose = { overlay = Overlay.NONE },
                )
            }
            Overlay.PICTURE -> PictureViewer(state.book.pictures, picture, text.animation, onClose = { overlay = Overlay.NONE })
            Overlay.GO_TO -> PageDialog(
                page = place.offset + 1,
                count = state.book.content.length,
                onChoose = {
                    overlay = Overlay.NONE
                    if (it != place.offset + 1) jump(it - 1)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.LINK -> LinkDialog(
                address = address,
                onOpen = {
                    overlay = Overlay.NONE
                    browse(context, address)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.END -> EndPanel(end, onClose = { overlay = Overlay.NONE })
            Overlay.LOOK_UP -> LookUpPanel(selected, notes.lookUpApp, actions::usedToLookUp, onClose = { overlay = Overlay.NONE })
            Overlay.NOTE -> NotePanel(
                note = state.book.content.notes[note].orEmpty(),
                text = text,
                ownFont = ownFont,
                onShow = state.book.content.places[note]?.let { place ->
                    {
                        overlay = Overlay.NONE
                        jump(place)
                    }
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.MENU -> {
                Menu(
                    title = state.book.title,
                    bookmarked = bookmarked,
                    onBookmark = { place.page?.let { actions.toggleBookmark(it, if (state.book.pages == null) state.text else null) } },
                    onSearch = when {
                        state.book.pages == null || state.pagesText != null -> ({ overlay = Overlay.SEARCH })
                        state.book.pages.isArt -> null
                        else -> ({ Toast.makeText(context, R.string.pdf_words_android, Toast.LENGTH_LONG).show() })
                    },
                    onText = { overlay = Overlay.TEXT },
                    onBack = onBack,
                )
                MenuBottom(
                    state = state,
                    place = place,
                    number = number,
                    rightToLeft = rightToLeft,
                    onJump = jump,
                    onJumpBack = jumpBack,
                    onJumpForward = jumpForward,
                    onContents = { overlay = Overlay.CONTENTS },
                    onNotes = { overlay = Overlay.NOTES },
                    onAuto = {
                        autoPercent = 100
                        overlay = Overlay.AUTO
                    },
                    onPage = { overlay = Overlay.GO_TO },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            Overlay.CONTENTS, Overlay.NOTES -> ContentsPanel(
                first = when {
                    overlay == Overlay.CONTENTS -> ContentsTab.CHAPTERS
                    notes.quotes.isEmpty() -> ContentsTab.BOOKMARKS
                    else -> ContentsTab.QUOTES
                },
                book = state.book,
                offset = place.offset,
                notes = notes,
                actions = actions,
                onChoose = {
                    overlay = Overlay.NONE
                    jump(it)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.TEXT -> TextPanel(text, rightToLeft.takeIf { state.book.pages != null }, state.book.pages?.isArt == false, onDirection, ownFont, fontError, look.own, onOwnText, onText, onChooseFont, brightness, Modifier.align(Alignment.BottomCenter))
        }
        lightFilter(text.warmth, brightness.level)?.let { LightFilter(it, Modifier.matchParentSize()) }
        // Far enough from the edge that the finger does not cover it, and above the filter: it shows the way back from the dark.
        if (brightness.isSliding) BrightnessMeter(brightness.level ?: 0f, Modifier.align(Alignment.CenterStart).padding(start = 88.dp))
    }
}

/** Which chapter this is and how many there are; null when there is only one. */
private fun chapterOf(state: ReaderState.Ready, offset: Int): Pair<Int, Int>? =
    (segmentAt(state.segments, offset) + 1 to state.segments.size).takeIf { it.second > 1 }

/** A thin line at the top, on both sides of a camera that may be in the middle. A small ribbon stands for a bookmark. */
@Composable
private fun ClockAndBattery(chapter: Pair<Int, Int>?, bookmarked: Boolean) {
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    var battery by remember { mutableStateOf<Battery?>(null) }
    DisposableEffect(context) {
        fun readTime() {
            time = DateFormat.getTimeFormat(context).format(Date())
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_BATTERY_CHANGED) return readTime()
                // Comes with every change, also when the phone is plugged in or unplugged.
                battery = batteryOf(
                    level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                    scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0),
                    plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
                    status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN),
                )
            }
        }
        readTime()
        val events = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        context.registerReceiver(receiver, events)
        onDispose { context.unregisterReceiver(receiver) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(horizontal = 24.dp),
        // The room for the camera.
        horizontalArrangement = Arrangement.spacedBy(32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        val style = MaterialTheme.typography.labelSmall
        Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
            Text(time, color = color, maxLines = 1, style = style)
            chapter?.let { (which, of) -> Text(stringResource(R.string.chapter_of, which, of), color = color, overflow = TextOverflow.Ellipsis, maxLines = 1, style = style) }
        }
        Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) {
            if (bookmarked) Icon(painterResource(R.drawable.ic_bookmark_set), stringResource(R.string.bookmark_here), Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
            battery?.let { (percent, charging) ->
                val spoken = stringResource(R.string.battery_charging, percent)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.battery, percent),
                        // With large letters the words give way, not the sign.
                        modifier = Modifier.weight(1f, fill = false).then(if (charging) Modifier.semantics { contentDescription = spoken } else Modifier),
                        color = color,
                        maxLines = 1,
                        style = style,
                    )
                    // As high as the line, so that it grows with the letters.
                    if (charging) Icon(painterResource(R.drawable.ic_charging), null, Modifier.size(with(LocalDensity.current) { style.lineHeight.toDp() }), color)
                }
            }
        }
    }
}

/** The line below the page. Right after a jump it also offers the way back. */
@Composable
private fun Progress(state: ReaderState.Ready, place: Place, number: PageNumber?, rightToLeft: Boolean, speed: Speed?, onJumpBack: () -> Unit) {
    val length = state.book.content.length
    // The empty texts keep the height while the first page is not there yet.
    val shown = place.page != null
    Box {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 14.dp)) {
            ChapterBar(state, if (!shown) 0 else if (percentAt(place, length) == 100) length else place.offset, rightToLeft)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val style = MaterialTheme.typography.labelMedium
                val page = number?.let { stringResource(R.string.page_of, it.page, it.of) }.orEmpty()
                Text(
                    text = when {
                        !shown -> ""
                        state.book.pages != null -> stringResource(R.string.page_of, place.offset + 1, length)
                        number == null -> ""
                        else -> stringResource(if (number.exact) R.string.page_short else R.string.page_short_guessed, number.page, number.of)
                    },
                    modifier = if (shown && number != null) Modifier.semantics { contentDescription = page } else Modifier,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    style = style,
                )
                // The way back after a jump needs this place.
                if (place.page != null && speed != null && percentAt(place, length) < 100 && !(place.returnTo != null && place.justJumped)) {
                    val end = segmentEnd(state.segments, place.offset, length)
                    if (state.segments.size > 1 && end < length) {
                        Text(stringResource(R.string.left_in_chapter, duration(speed.timeFor(end - place.offset))), Modifier.weight(1f, fill = false).padding(start = 8.dp), overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = style)
                    }
                    Text(stringResource(R.string.left_in_book, duration(speed.timeFor(length - place.offset))), Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = style)
                }
                Text(if (!shown) "" else stringResource(R.string.percent, percentAt(place, length)), fontWeight = FontWeight.Bold, style = style)
            }
        }
        if (place.returnTo != null && place.justJumped) {
            Text(
                text = stringResource(R.string.back_to_percent, percentOf(place.returnTo, length)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .clickable(onClick = onJumpBack, role = Role.Button)
                    // The place to tap reaches above the words, which stay on the line of the others.
                    .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 14.dp),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/** Divided into chapters, so it shows both the place in the book and in the chapter. It fills up to the side where the next page is. */
@Composable
internal fun ChapterBar(state: ReaderState.Ready, offset: Int, rightToLeft: Boolean, modifier: Modifier = Modifier) {
    val length = state.book.content.length
    val read = MaterialTheme.colorScheme.primary
    val unread = MaterialTheme.colorScheme.pages
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val gap = if (state.segments.size > 30) 1.dp.toPx() else 2.dp.toPx()
        val shown = size.width * offset / length
        state.segments.forEachIndexed { i, start ->
            val left = size.width * start / length
            val right = if (i == state.segments.lastIndex) size.width else size.width * state.segments[i + 1] / length - gap
            if (right <= left) return@forEachIndexed
            fun draw(color: Color, to: Float) = drawRect(color, Offset(if (rightToLeft) size.width - to else left, 0f), Size(to - left, size.height))
            draw(unread, right)
            if (shown > left) draw(read, minOf(shown, right))
        }
    }
}

@Composable
private fun FullScreen(barsVisible: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(controller, barsVisible) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (barsVisible) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { }
    }
    DisposableEffect(controller) {
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** The clock and the buttons of the phone. The page, and the screen for a password, may be dark while the rest of the app is light. */
@Composable
private fun BarSigns(darkPage: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(controller, darkPage) {
        val before = controller.isAppearanceLightStatusBars
        controller.isAppearanceLightStatusBars = !darkPage
        controller.isAppearanceLightNavigationBars = !darkPage
        onDispose {
            controller.isAppearanceLightStatusBars = before
            controller.isAppearanceLightNavigationBars = before
        }
    }
}

@Composable
private fun TurnWithVolumeKeys(onTurn: (Int) -> Unit) {
    val keys = (LocalActivity.current as? MainActivity)?.volumeKeys ?: return
    val turn by rememberUpdatedState(onTurn)
    DisposableEffect(keys) {
        val mine: (Int) -> Unit = { turn(it) }
        keys.onTurn = mine
        // When another book is opened over this one, its page may be there before this one is gone.
        onDispose { if (keys.onTurn === mine) keys.onTurn = null }
    }
}

/** Reading a page can take longer than the screen timeout of the phone. */
@Composable
private fun KeepScreenOn(page: Page?) {
    val view = LocalView.current
    LaunchedEffect(view, page) {
        view.keepScreenOn = true
        delay(SCREEN_ON_MS)
        view.keepScreenOn = false
    }
    DisposableEffect(view) {
        onDispose { view.keepScreenOn = false }
    }
}

private val PlaceSaver = listSaver<QuotePlace, Int>(
    save = { listOf(it.start, it.end) + it.letters?.let { letters -> listOf(letters.start, letters.end) }.orEmpty() },
    restore = { QuotePlace(it[0], it[1], if (it.size > 2) TextRange(it[2], it[3]) else null) },
)

private fun css(color: Color): String = "#%06x".format(color.toArgb() and 0xFFFFFF)
