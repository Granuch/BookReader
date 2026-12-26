package io.github.granuch.tomesmith.update

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What Android does for an update. */
interface Installation {
    /** Whether the user has allowed Tomesmith to install apps at all. */
    fun isAllowed(): Boolean

    /** Why [apk] must not replace the installed app, or null. */
    fun check(apk: File): UpdateProblem?

    /**
     * Hands [apk] to Android. When that succeeds, Android ends the app, so an answer usually means that nothing was
     * installed. Android may want to ask the user first; then [onQuestion] is called, and its question is on the screen.
     */
    suspend fun install(apk: File, onQuestion: () -> Unit): UpdateProblem?

    /** Shows the question of Android once more, because the user has left it without an answer. */
    fun askAgain()

    /** Forgets what an interrupted update has left with Android. */
    fun clean()
}

/** [installed] is what a new version is compared with, and [userAction] whether Android has to ask, as far as that is up to the app. */
class Installer(
    private val context: Context,
    private val installed: () -> AppIdentity = { identityOf(context) },
    private val userAction: Int = SessionParams.USER_ACTION_NOT_REQUIRED,
) : Installation {
    private val installer get() = context.packageManager.packageInstaller
    private var question: Intent? = null

    override fun isAllowed(): Boolean = context.packageManager.canRequestPackageInstalls()

    // With this flag Android also makes sure that the signature fits every byte of the file.
    override fun check(apk: File): UpdateProblem? = problemOf(context.packageManager.getPackageArchiveInfo(apk.path, WITH_SIGNERS)?.identity(), installed())

    override suspend fun install(apk: File, onQuestion: () -> Unit): UpdateProblem? {
        val answers = Channel<Intent>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                answers.trySend(intent)
            }
        }
        val action = context.packageName + ".UPDATE_ANSWER"
        // Other apps cannot reach it. Android can, because it sends the answer in the name of this app.
        context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        var session: Int? = null
        // A second way to hear that it is over. Without it a lost answer would leave the user waiting for nothing.
        val main = Handler(Looper.getMainLooper())
        val ending = object : PackageInstaller.SessionCallback() {
            override fun onCreated(sessionId: Int) = Unit
            override fun onBadgingChanged(sessionId: Int) = Unit
            override fun onActiveChanged(sessionId: Int, active: Boolean) = Unit
            override fun onProgressChanged(sessionId: Int, progress: Float) = Unit
            override fun onFinished(sessionId: Int, success: Boolean) {
                // The answer itself says more, so it goes first.
                val status = if (success) PackageInstaller.STATUS_SUCCESS else if (question != null) PackageInstaller.STATUS_FAILURE_ABORTED else PackageInstaller.STATUS_FAILURE
                val answer = Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId).putExtra(PackageInstaller.EXTRA_STATUS, status)
                main.postDelayed({ answers.trySend(answer) }, ANSWER_FIRST_MS)
            }
        }
        val installer = installer
        installer.registerSessionCallback(ending, main)
        try {
            val id = installer.createSession(paramsFor(apk)).also { session = it }
            withContext(Dispatchers.IO) {
                installer.openSession(id).use { open ->
                    open.openWrite(apk.name, 0, apk.length()).use { output ->
                        apk.inputStream().use { it.copyTo(output) }
                        open.fsync(output)
                    }
                    // Android adds its answer to it, so it has to be mutable. The package makes sure that nobody else hears it.
                    val answer = Intent(action).setPackage(context.packageName)
                    open.commit(PendingIntent.getBroadcast(context, id, answer, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
                }
            }
            val problem = result(id, answers, onQuestion)
            session = null
            return problem
        } catch (e: IOException) {
            return refused(e)
        } catch (e: SecurityException) {
            return refused(e)
        } catch (e: IllegalStateException) {
            return refused(e)
        } finally {
            context.unregisterReceiver(receiver)
            installer.unregisterSessionCallback(ending)
            question = null
            session?.let(::forget)
        }
    }

    private fun paramsFor(apk: File) = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
        // Android then refuses another app by itself too.
        setAppPackageName(context.packageName)
        setSize(apk.length())
        setInstallReason(PackageManager.INSTALL_REASON_USER)
        // The user has just tapped "Update". Phones may ask all the same, and some always do.
        setRequireUserAction(userAction)
    }

    /** Waits until Android is done. It has to say something soon, but the user may think about its question. */
    private suspend fun result(session: Int, answers: Channel<Intent>, onQuestion: () -> Unit): UpdateProblem? {
        while (true) {
            val answer = (if (question == null) withTimeoutOrNull(PATIENCE_MS) { answers.receive() } else answers.receive()) ?: throw IOException("Android does not answer")
            if (answer.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session) continue
            val status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                question = answer.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: throw IOException("Android asks nothing")
                onQuestion()
                askAgain()
                continue
            }
            Log.i(TAG, "Android has ended the installation with $status: ${answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
            return when (status) {
                PackageInstaller.STATUS_SUCCESS -> null
                PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateProblem.STOPPED
                PackageInstaller.STATUS_FAILURE_BLOCKED -> UpdateProblem.BLOCKED
                PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateProblem.NO_SPACE
                else -> UpdateProblem.INSTALL
            }
        }
    }

    override fun askAgain() {
        try {
            question?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "The question of Android cannot be shown", e)
        }
    }

    // One that was handed over already may be waiting for an answer of the user.
    override fun clean() = installer.mySessions.filter { !it.isCommitted }.forEach { forget(it.sessionId) }

    private fun forget(session: Int) = try {
        installer.abandonSession(session)
    } catch (e: SecurityException) {
        // That is how Android says that there is no such session any more.
        Log.i(TAG, "The installation is over already", e)
        Unit
    }

    private fun refused(e: Exception): UpdateProblem {
        Log.w(TAG, "Android does not take the new version", e)
        return UpdateProblem.INSTALL
    }

    companion object {
        private const val TAG = "Installer"
        private const val PATIENCE_MS = 3 * 60_000L
        private const val ANSWER_FIRST_MS = 3_000L
        private val WITH_SIGNERS = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())

        /** An installed app, usually this one. */
        fun identityOf(context: Context, packageName: String = context.packageName): AppIdentity = context.packageManager.getPackageInfo(packageName, WITH_SIGNERS).identity()

        /** Whether this app came as an update of itself. After the first installation both times are the same. */
        fun wasUpdated(context: Context): Boolean = context.packageManager.getPackageInfo(context.packageName, 0).run { lastUpdateTime != firstInstallTime }

        private fun PackageInfo.identity() = AppIdentity(packageName, longVersionCode, signingInfo?.apkContentsSigners.orEmpty().mapTo(HashSet()) { sha256(it.toByteArray()) })
    }
}
