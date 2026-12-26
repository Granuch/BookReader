package io.github.granuch.tomesmith.ui

import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.granuch.tomesmith.AppContainer
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.backup.BackupSection
import io.github.granuch.tomesmith.backup.BackupSettings
import io.github.granuch.tomesmith.backup.BackupState
import io.github.granuch.tomesmith.backup.RestoreDialog
import io.github.granuch.tomesmith.backup.RestoreViewModel
import io.github.granuch.tomesmith.catalog.CatalogViewModel
import io.github.granuch.tomesmith.data.FbReader
import io.github.granuch.tomesmith.data.folderName
import io.github.granuch.tomesmith.data.folderStart
import io.github.granuch.tomesmith.library.BookScreen
import io.github.granuch.tomesmith.library.BookSearchScreen
import io.github.granuch.tomesmith.library.BookSearchViewModel
import io.github.granuch.tomesmith.library.BookViewModel
import io.github.granuch.tomesmith.library.CorrectionScreen
import io.github.granuch.tomesmith.library.CorrectionViewModel
import io.github.granuch.tomesmith.library.ImportDialog
import io.github.granuch.tomesmith.library.ImportState
import io.github.granuch.tomesmith.library.ImportViewModel
import io.github.granuch.tomesmith.library.LibraryScreen
import io.github.granuch.tomesmith.library.LibraryViewModel
import io.github.granuch.tomesmith.library.QuotesScreen
import io.github.granuch.tomesmith.library.QuotesViewModel
import io.github.granuch.tomesmith.library.RemovalDialog
import io.github.granuch.tomesmith.library.ReviewScreen
import io.github.granuch.tomesmith.library.ReviewViewModel
import io.github.granuch.tomesmith.library.SeriesScreen
import io.github.granuch.tomesmith.library.SeriesViewModel
import io.github.granuch.tomesmith.library.ShelfScreen
import io.github.granuch.tomesmith.library.ShelfViewModel
import io.github.granuch.tomesmith.library.VersionsScreen
import io.github.granuch.tomesmith.library.VersionsViewModel
import io.github.granuch.tomesmith.library.readPicture
import io.github.granuch.tomesmith.library.withoutData
import io.github.granuch.tomesmith.reader.Arrival
import io.github.granuch.tomesmith.reader.EndActions
import io.github.granuch.tomesmith.reader.NotesViewModel
import io.github.granuch.tomesmith.reader.ReaderScreen
import io.github.granuch.tomesmith.reader.ReaderViewModel
import io.github.granuch.tomesmith.reader.TextViewModel
import io.github.granuch.tomesmith.settings.CatalogSection
import io.github.granuch.tomesmith.settings.SettingsScreen
import io.github.granuch.tomesmith.settings.TransferDialog
import io.github.granuch.tomesmith.settings.TransferSection
import io.github.granuch.tomesmith.settings.TransferViewModel
import io.github.granuch.tomesmith.settings.VersionViewModel
import io.github.granuch.tomesmith.settings.installedVersion
import io.github.granuch.tomesmith.stats.StatisticsScreen
import io.github.granuch.tomesmith.stats.StatisticsViewModel
import io.github.granuch.tomesmith.update.GreetingDialog
import io.github.granuch.tomesmith.update.UpdateDialog
import io.github.granuch.tomesmith.upload.LOCAL_NETWORK_PERMISSION
import io.github.granuch.tomesmith.upload.UploadScreen
import io.github.granuch.tomesmith.upload.UploadViewModel
import io.github.granuch.tomesmith.upload.needsLocalNetworkPermission
import io.github.granuch.tomesmith.upload.uploadPage
import io.github.granuch.tomesmith.upload.wifiAddress
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
private data object LibraryRoute : NavKey

@Serializable
private data object VersionsRoute : NavKey

@Serializable
private data object StatisticsRoute : NavKey

@Serializable
private data object SettingsRoute : NavKey

@Serializable
private data object UploadRoute : NavKey

@Serializable
private data class ReaderRoute(val bookId: Long, val visited: Int? = null, val query: String? = null, val nth: Int = 0) : NavKey

/** The search in the texts of all books. */
@Serializable
private data class BookSearchRoute(val query: String) : NavKey

/** The quotes of all books when [bookId] is null. */
@Serializable
private data class QuotesRoute(val bookId: Long? = null) : NavKey

@Serializable
private data class BookRoute(val bookId: Long) : NavKey

@Serializable
private data class CorrectionRoute(val bookId: Long) : NavKey

/** Named by its name, because corrections of the user have no other sign for a series. */
@Serializable
private data class SeriesRoute(val name: String) : NavKey

/** One book without data after another. */
@Serializable
private data object ReviewRoute : NavKey

/** A new shelf when [shelfId] is null; it may begin with [bookId] on it. */
@Serializable
private data class ShelfRoute(val shelfId: Long?, val bookId: Long? = null) : NavKey

private class Tab(val route: NavKey, @get:DrawableRes val icon: Int, @get:StringRes val label: Int)

private val Tabs = listOf(
    Tab(LibraryRoute, R.drawable.ic_library, R.string.tab_library),
    Tab(QuotesRoute(), R.drawable.ic_quote, R.string.quotes),
    Tab(StatisticsRoute, R.drawable.ic_statistics, R.string.tab_statistics),
    Tab(SettingsRoute, R.drawable.ic_settings, R.string.tab_settings),
)

/** Connects the screens with the data and with each other. A new start opens [firstBook] at once. */
@Composable
fun MainScreen(container: AppContainer, firstBook: Long?, imports: ImportViewModel) {
    // The library is always at the bottom, so Back leads to it from everywhere.
    val backStack = rememberNavBackStack(*listOfNotNull(LibraryRoute, firstBook?.let(::ReaderRoute)).toTypedArray())
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
        if (folder != null) container.updater.chooseFolder(folder.toString())
    }
    val chooseFolder = { picker.launch(null) }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
        if (folder != null) container.backups.chooseFolder(folder.toString())
    }

    val import by imports.state.collectAsStateWithLifecycle()
    LaunchedEffect(import) {
        val route = (import as? ImportState.Done)?.let { ReaderRoute(it.bookId) } ?: return@LaunchedEffect
        if (backStack.last() != route) {
            while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
            backStack.add(route)
        }
        imports.finish()
    }
    ImportDialog(import, imports::finish)
    val greeting by container.greeter.greeting.collectAsStateWithLifecycle()
    GreetingDialog(greeting, container.greeter::close)

    Scaffold(
        bottomBar = {
            if (Tabs.any { it.route == backStack.last() }) TabBar(selected = backStack.last()) { route ->
                while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                if (route != LibraryRoute) backStack.add(route)
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
            transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
            popTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
            predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
            entryProvider = entryProvider {
                entry<LibraryRoute> {
                    val model = viewModel { LibraryViewModel(container.library, container.settings, container.updater) }
                    LifecycleStartEffect(model) {
                        model.refresh()
                        onStopOrDispose { }
                    }
                    val state by model.state.collectAsStateWithLifecycle()
                    val backupState by container.backups.state.collectAsStateWithLifecycle()
                    state?.let {
                        LibraryScreen(
                            state = it,
                            backupProblem = when (backupState) {
                                BackupState.FAILED -> R.string.backup_failed_notice
                                BackupState.BOOKS_FAILED -> R.string.backup_books_failed_notice
                                BackupState.IDLE, BackupState.RUNNING -> null
                            },
                            coverFile = container.covers::file,
                            onOpen = { id -> backStack.add(ReaderRoute(id)) },
                            onAbout = { id -> backStack.add(BookRoute(id)) },
                            onShelf = { id -> backStack.add(ShelfRoute(id)) },
                            onSeries = { name -> backStack.add(SeriesRoute(name)) },
                            onVersions = { backStack.add(VersionsRoute) },
                            onSearchBooks = { query -> backStack.add(BookSearchRoute(query)) },
                            onView = model::setView,
                            onChooseFolder = chooseFolder,
                            onRefresh = model::refresh,
                            onBackUp = container.backups::backUpNow,
                            contentPadding = padding,
                        )
                    }
                }
                entry<BookRoute> { route ->
                    val model = viewModel { BookViewModel(route.bookId, container.library, container.reading, container.notes, container.remover) }
                    val removed: () -> Unit = { backStack.remove(route) }
                    val problem by model.problem.collectAsStateWithLifecycle()
                    val currentFolder by container.settings.folder.collectAsStateWithLifecycle(null)
                    // The folder can be read already. Choosing it again is the way to allow more.
                    val permission = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
                        if (folder != null) model.allowAndRemove(folder.toString(), removed)
                    }
                    RemovalDialog(problem, onChooseFolder = { model.closeProblem(); permission.launch(currentFolder?.let(::folderStart)) }, onClose = model::closeProblem)
                    val details by model.state.collectAsStateWithLifecycle()
                    val scan by container.updater.state.collectAsStateWithLifecycle()
                    details?.let {
                        BookScreen(
                            details = it,
                            coverFile = container.covers::file,
                            scan = scan,
                            onOpen = { id -> backStack.add(ReaderRoute(id)) },
                            onStatus = model::setStatus,
                            onFinish = model::setFinish,
                            onRemoveFinish = model::removeFinish,
                            onShelf = model::setShelf,
                            onFavorite = model::setFavorite,
                            onEncoding = model::setEncoding,
                            onNewShelf = { backStack.add(ShelfRoute(null, route.bookId)) },
                            onQuotes = { backStack.add(QuotesRoute(route.bookId)) },
                            onSeries = { name -> if (backStack.getOrNull(backStack.lastIndex - 1) == SeriesRoute(name)) backStack.remove(route) else backStack.add(SeriesRoute(name)) },
                            onCorrect = { backStack.add(CorrectionRoute(route.bookId)) },
                            onRemove = { model.remove(removed) },
                            onBack = { backStack.remove(route) },
                            contentPadding = padding,
                        )
                    }
                }
                entry<VersionsRoute> { route ->
                    val model = viewModel { VersionsViewModel(container.library, container.versionCleaner, container.remover) }
                    val state by model.state.collectAsStateWithLifecycle()
                    val problem by model.problem.collectAsStateWithLifecycle()
                    val working by model.working.collectAsStateWithLifecycle()
                    val currentFolder by container.settings.folder.collectAsStateWithLifecycle(null)
                    val close: () -> Unit = { backStack.remove(route) }
                    // Kept as what is NOT chosen, because everything is chosen at first.
                    var spared by rememberSaveable { mutableStateOf(emptyList<Long>()) }
                    val old = state?.groups.orEmpty().flatMap { group -> group.old.map { it.id } }.toSet()
                    val chosen = old - spared.toSet()
                    val permission = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
                        if (folder != null) model.allowAndClean(folder.toString(), chosen, close)
                    }
                    state?.let {
                        VersionsScreen(
                            state = it,
                            chosen = chosen,
                            working = working,
                            coverFile = container.covers::file,
                            onChoose = { now -> spared = (old - now).toList() },
                            onDone = { model.clean(chosen, close) },
                            onBack = close,
                            contentPadding = padding,
                        )
                    }
                    RemovalDialog(problem, onChooseFolder = { model.closeProblem(); permission.launch(currentFolder?.let(::folderStart)) }, onClose = model::closeProblem)
                }
                entry<CorrectionRoute> { route ->
                    val close: () -> Unit = { backStack.remove(route) }
                    CorrectionEntry(container, route.bookId, onSaved = close, onBack = close, contentPadding = padding)
                }
                entry<ReviewRoute> { route ->
                    val model = viewModel { ReviewViewModel(container.library, createSavedStateHandle()) }
                    val review by model.state.collectAsStateWithLifecycle()
                    val close: () -> Unit = { backStack.remove(route) }
                    review?.let {
                        ReviewScreen(it, onSkip = model::next, onLeave = model::leaveAsIs, onDone = close, contentPadding = padding) { book ->
                            CorrectionEntry(container, book, onSaved = { model.next(book) }, onBack = close, contentPadding = PaddingValues(0.dp), searchFirst = true)
                        }
                    }
                }
                entry<SeriesRoute> { route ->
                    val model = viewModel { SeriesViewModel(route.name, container.library, container.reading) }
                    val state by model.state.collectAsStateWithLifecycle()
                    val scan by container.updater.state.collectAsStateWithLifecycle()
                    state?.let {
                        SeriesScreen(it, container.covers::file, scan, onOpen = { id -> backStack.add(ReaderRoute(id)) }, onAbout = { id -> backStack.add(BookRoute(id)) }, onBack = { backStack.remove(route) }, contentPadding = padding)
                    }
                }
                entry<ShelfRoute> { route ->
                    val model = viewModel { ShelfViewModel(route.shelfId, route.bookId, container.library) }
                    val form by model.form.collectAsStateWithLifecycle()
                    val close: () -> Unit = { backStack.remove(route) }
                    form?.let {
                        ShelfScreen(it, container.covers::file, onSave = { name, books -> model.save(name, books, close) }, onRemove = { model.remove(close) }, onBack = close, padding)
                    }
                }
                entry<ReaderRoute> { route ->
                    val model = viewModel { ReaderViewModel(route.bookId, container.opener, container.library, container.reading, container.recorder, container.updater::refresh, createSavedStateHandle(), route.visited) }
                    LifecycleResumeEffect(model, greeting == null) {
                        // Nobody reads the page behind the news.
                        if (greeting == null) container.recorder.resumed()
                        onPauseOrDispose { container.readingPaused() }
                    }
                    val state by model.state.collectAsStateWithLifecycle()
                    val place by model.place.collectAsStateWithLifecycle()
                    val speed by model.speed.collectAsStateWithLifecycle()
                    val direction by model.direction.collectAsStateWithLifecycle()
                    val lookModel = viewModel { TextViewModel(route.bookId, container.settings, container.library, container.fonts) }
                    val look by lookModel.look.collectAsStateWithLifecycle()
                    val fontError by lookModel.fontError.collectAsStateWithLifecycle()
                    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file: Uri? ->
                        if (file != null) lookModel.addFont(file)
                    }
                    val notesModel = viewModel { NotesViewModel(route.bookId, container.notes, container.library, container.settings, container.covers::file) }
                    val notes by notesModel.state.collectAsStateWithLifecycle()
                    look?.let {
                        ReaderScreen(
                            state = state,
                            place = place,
                            speed = speed,
                            look = it,
                            direction = direction,
                            arrival = route.query?.let { words -> route.visited?.let { Arrival(words, it, route.nth) } },
                            fontError = fontError,
                            fonts = container.fonts,
                            onPage = model::onPage,
                            onRest = model::onRest,
                            onRead = model::onRead,
                            onJump = model::jump,
                            onJumpBack = model::jumpBack,
                            onJumpForward = model::jumpForward,
                            onFailure = model::onFailure,
                            onPassword = model::unlock,
                            onText = lookModel::change,
                            onOwnText = lookModel::setOwn,
                            onBrightness = lookModel::setBrightness,
                            onDirection = model::setDirection,
                            // Many file managers do not know the type of a font, so every file is offered.
                            onChooseFont = { fontPicker.launch(arrayOf("*/*")) },
                            notes = notes,
                            actions = notesModel,
                            end = EndActions(
                                state = model.end,
                                coverFile = container.covers::file,
                                onRead = { id -> backStack[backStack.lastIndex] = ReaderRoute(id) },
                                onFavorite = model::setFavorite,
                                // The book may have been opened from the page of its series or from a quote.
                                onLibrary = { while (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                            ),
                            onBack = { backStack.remove(route) },
                        )
                    }
                }
                entry<BookSearchRoute> { route ->
                    val model = viewModel { BookSearchViewModel(route.query, container.search, createSavedStateHandle()) }
                    val query by model.query.collectAsStateWithLifecycle()
                    val state by model.state.collectAsStateWithLifecycle()
                    BookSearchScreen(
                        query = query,
                        state = state,
                        onSearch = model::find,
                        onOpen = { id, words, hit -> backStack.add(ReaderRoute(id, hit.start, words, hit.nth)) },
                        onBack = { backStack.remove(route) },
                        contentPadding = padding,
                    )
                }
                entry<QuotesRoute> { route ->
                    val model = viewModel { QuotesViewModel(route.bookId, container.library, container.notes) }
                    val groups by model.state.collectAsStateWithLifecycle()
                    groups?.let {
                        QuotesScreen(
                            all = it,
                            onOpen = { id, offset -> backStack.add(ReaderRoute(id, offset)) },
                            onRemove = model::remove,
                            onBack = if (route.bookId == null) null else ({ backStack.remove(route) }),
                            contentPadding = padding,
                        )
                    }
                }
                entry<StatisticsRoute> {
                    val model = viewModel { StatisticsViewModel(container.reading, container.library, createSavedStateHandle()) }
                    val state by model.state.collectAsStateWithLifecycle()
                    state?.let { StatisticsScreen(it, container.covers::file, model::choose, model::move, model::show, model::delete, padding) }
                }
                entry<UploadRoute> {
                    val context = LocalContext.current
                    val model = viewModel {
                        val app = context.applicationContext
                        UploadViewModel(app.getSystemService(ConnectivityManager::class.java).wifiAddress(), { nonce -> uploadPage(app.resources, nonce) }, container.receiver)
                    }
                    var allowed by remember { mutableStateOf(!needsLocalNetworkPermission || context.checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED) }
                    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
                    val activity = LocalActivity.current
                    LifecycleStartEffect(model, allowed) {
                        if (allowed) model.start()
                        // Turning the phone around is not leaving.
                        onStopOrDispose { if (activity?.isChangingConfigurations != true) model.stop() }
                    }
                    val state by model.state.collectAsStateWithLifecycle()
                    val events by model.events.collectAsStateWithLifecycle()
                    UploadScreen(state, events, allowed, { permission.launch(LOCAL_NETWORK_PERMISSION) }, model::again, { backStack.remove(UploadRoute) }, padding)
                }
                entry<SettingsRoute> {
                    val bare by remember { combine(container.library.books(), container.library.leftAsIs(), ::withoutData) }.collectAsStateWithLifecycle(emptyList())
                    val theme by container.settings.theme.collectAsStateWithLifecycle(null)
                    val folder by container.settings.folder.collectAsStateWithLifecycle(null)
                    val backupFolder by container.settings.backupFolder.collectAsStateWithLifecycle(null)
                    val lastBackupAt by container.settings.lastBackupAt.collectAsStateWithLifecycle(null)
                    val backupState by container.backups.state.collectAsStateWithLifecycle()
                    val restore = viewModel { RestoreViewModel(container.backups, container::restart) }
                    val step by restore.step.collectAsStateWithLifecycle()
                    val context = LocalContext.current
                    val hasFbReader = remember { FbReader.isInstalled(context.packageManager) }
                    val transfer = viewModel { TransferViewModel(FbReader.open(context.contentResolver), container.transfer) }
                    val transferState by transfer.state.collectAsStateWithLifecycle()
                    val googleKey by container.settings.googleKey.collectAsStateWithLifecycle(null)
                    val versionModel = viewModel { VersionViewModel(installedVersion(context.applicationContext)) }
                    val newest by versionModel.state.collectAsStateWithLifecycle()
                    val update by container.appUpdater.state.collectAsStateWithLifecycle()
                    LifecycleResumeEffect(container) {
                        container.appUpdater.onScreen.value = true
                        onPauseOrDispose { container.appUpdater.onScreen.value = false }
                    }
                    val updateBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { chosen: Uri? ->
                        if (chosen != null) container.appUpdater.backUpInto(chosen.toString())
                    }
                    theme?.let {
                        SettingsScreen(
                            theme = it,
                            folderName = folder?.let(::folderName),
                            onTheme = { chosen -> container.scope.launch { container.settings.setTheme(chosen) } },
                            onChooseFolder = chooseFolder,
                            onReceive = { backStack.add(UploadRoute) },
                            newest = newest,
                            onCheckVersion = versionModel::check,
                            onUpdate = container.appUpdater::offer,
                            contentPadding = padding,
                            backup = {
                                BackupSection(
                                    backup = BackupSettings(backupFolder?.let(::folderName), lastBackupAt, backupState),
                                    onChooseFolder = { backupPicker.launch(null) },
                                    onBackUp = container.backups::backUpNow,
                                    onRestore = restore::begin,
                                )
                            },
                            catalog = { CatalogSection(googleKey != null, bare.size, { backStack.add(ReviewRoute) }) { key -> container.scope.launch { container.settings.setGoogleKey(key) } } },
                            transfer = if (hasFbReader) ({ TransferSection(transfer::search) }) else null,
                        )
                        TransferDialog(transferState, transfer::confirm, transfer::close)
                        RestoreDialog(step, restore::choose, restore::confirm, restore::close)
                        UpdateDialog(update, container.appUpdater, backupFolder?.let(::folderName), onChooseFolder = { updateBackupPicker.launch(null) })
                    }
                }
            },
        )
    }
}

/** The form for one book. It is a screen of its own, and a part of the one that goes through several books. */
@Composable
private fun CorrectionEntry(container: AppContainer, bookId: Long, onSaved: () -> Unit, onBack: () -> Unit, contentPadding: PaddingValues, searchFirst: Boolean = false) {
    val model = viewModel(key = "form $bookId") { CorrectionViewModel(bookId, container.library, container.ownCovers) }
    val form by model.form.collectAsStateWithLifecycle()
    val catalog = viewModel(key = "catalogue $bookId") { CatalogViewModel(container.settings.googleKey, { container.opener.clues(bookId) }, findKin = { container.series.find(bookId, it.names) }) }
    val clues by catalog.clues.collectAsStateWithLifecycle()
    val kin by catalog.kin.collectAsStateWithLifecycle()
    val catalogState by catalog.state.collectAsStateWithLifecycle()
    val googleKey by container.settings.googleKey.collectAsStateWithLifecycle(null)
    val cover by model.cover.collectAsStateWithLifecycle()
    val coverFailed by model.coverFailed.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val pictureScope = rememberCoroutineScope()
    val picturePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picture: Uri? ->
        if (picture != null) pictureScope.launch { model.chooseCover(readPicture(resolver, picture)) }
    }
    form?.let {
        CorrectionScreen(
            form = it,
            cover = cover,
            coverFailed = coverFailed,
            coverFile = container.covers::file,
            onPickCover = { picturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onCoverFromFile = model::coverFromFile,
            catalog = catalogState,
            hasKey = googleKey != null,
            clues = clues,
            kin = kin,
            onLookInside = catalog::lookInside,
            onSearch = catalog::search,
            onSearchText = catalog::searchText,
            // The words are in the form at once, and the picture comes when it has arrived.
            onChoose = { book -> if (book.picture == null) catalog.close() else catalog.choose(book, model::chooseCover) },
            onCloseCatalog = catalog::close,
            onSave = { entered -> model.save(entered, onSaved) },
            onBack = onBack,
            contentPadding = contentPadding,
            searchFirst = searchFirst,
        )
    }
}

@Composable
private fun TabBar(selected: NavKey, onSelect: (NavKey) -> Unit) {
    Column(
        Modifier
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (tab in Tabs) {
                val active = tab.route == selected
                val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab.route) }),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(painterResource(tab.icon), null, Modifier.size(22.dp), tint = color)
                    Text(
                        text = stringResource(tab.label),
                        color = color,
                        fontWeight = if (active) FontWeight.SemiBold else null,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}
