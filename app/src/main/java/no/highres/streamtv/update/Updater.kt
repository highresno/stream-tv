package no.highres.streamtv.update

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import no.highres.streamtv.BuildConfig
import no.highres.streamtv.R
import no.highres.streamtv.core.update.Change
import no.highres.streamtv.core.update.Channel
import no.highres.streamtv.core.update.Pending
import no.highres.streamtv.core.update.UpdatePlan
import no.highres.streamtv.core.update.shortHash
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One step of an update in progress. [fraction] is the whole update's progress, 0..1. */
data class UpdateProgress(
    val targetSha: String,
    val targetMessage: String,
    val step: Int,
    val steps: Int,
    val stepName: String,
    val detail: String,
    val fraction: Float,
    val cancellable: Boolean,
)

enum class NoticeKind { OFFLINE, DOWNLOAD_FAILED, INSTALL_FAILED, CRASHED }

data class Notice(val kind: NoticeKind, val hash: String = "")

enum class ToastKind { NEW_CHANGE, AUTO_COUNTDOWN, UPDATED, WAITING, CANCELLED, BACK_ONLINE }

data class UpdateToast(val kind: ToastKind, val hash: String = "", val message: String = "")

data class UpdateUi(
    val installed: Channel,
    val installedSha: String,
    val installedMessage: String,
    val installedTime: Long,
    val selected: Channel,
    val feeds: Map<Channel, FeedEntry> = emptyMap(),
    /** Channels known to have no published build yet. */
    val empty: Set<Channel> = emptySet(),
    val checkedAt: Long = 0,
    val checking: Boolean = false,
    val newChange: Boolean = false,
    val progress: UpdateProgress? = null,
    val restarting: Boolean = false,
    val notice: Notice? = null,
    val toast: UpdateToast? = null,
    val confirmPlaying: Boolean = false,
    val autoUpdate: Boolean = false,
    val history: List<HistoryEntry> = emptyList(),
    val flagged: Set<String> = emptySet(),
) {
    val pending: Pending? get() = feeds[selected]?.let { UpdatePlan.pending(installed, installedSha, installedTime, it.build) }
}

/**
 * The in-app updater. Each channel is its own app (Stable: no.highres.streamtv, Experimental: …experimental),
 * because Android cannot install an older build over a newer one. Builds come from the repo's GitHub releases.
 */
class Updater(private val context: Context, private val isPlaying: () -> Boolean, private val stopPlayback: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val feed = BuildFeed(http)
    private val installer = ApkInstaller(context, http)
    private val store = UpdateStore(context)
    private val installed = Channel.of(BuildConfig.CHANNEL)
    private val startedAt = SystemClock.uptimeMillis()

    private val _ui = MutableStateFlow(
        UpdateUi(
            installed = installed, installedSha = BuildConfig.GIT_SHA, installedMessage = BuildConfig.GIT_SUBJECT,
            installedTime = BuildConfig.GIT_TIME, selected = installed, autoUpdate = store.autoUpdate,
            history = store.history, flagged = store.flagged,
        ),
    )
    val ui: StateFlow<UpdateUi> = _ui

    private var pollJob: Job? = null
    private var updateJob: Job? = null
    private var toastJob: Job? = null
    private var seenHead: String? = null
    private var wasOffline = false

    /** Called once at app start: records a finished update, notices a crash last run, and watches for crashes now. */
    fun onAppStart() {
        val sha = BuildConfig.GIT_SHA
        val last = store.lastSha
        if (last != null && last != sha) {
            val notes = store.pendingNotes(sha) ?: listOf(BuildConfig.GIT_SUBJECT)
            store.history = listOf(HistoryEntry(nowSec(), installed.name.lowercase(), sha, notes)) + store.history
            _ui.update { it.copy(history = store.history) }
            showToast(UpdateToast(ToastKind.UPDATED, shortHash(sha), notes.firstOrNull().orEmpty()))
        }
        store.lastSha = sha
        store.takeCrashed()?.takeIf { it == sha }?.let { _ui.update { u -> u.copy(notice = Notice(NoticeKind.CRASHED, shortHash(it))) } }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            if (SystemClock.uptimeMillis() - startedAt < HEALTHY_AFTER_MS) store.flag(sha)
            previous?.uncaughtException(t, e)
        }
    }

    /** While the app is visible: Experimental checks every 15 s, Stable at start and every 6 h. */
    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                check(installed, quiet = true)
                delay(if (installed == Channel.EXPERIMENTAL) 15_000 else 6 * 3600_000L)
            }
        }
    }

    fun stopPolling() { pollJob?.cancel(); pollJob = null }

    fun select(channel: Channel) {
        if (_ui.value.progress != null) return
        _ui.update { it.copy(selected = channel, notice = it.notice?.takeIf { n -> n.kind == NoticeKind.CRASHED }) }
        if (_ui.value.feeds[channel] == null) scope.launch { check(channel, quiet = false) }
    }

    fun checkNow() { scope.launch { check(_ui.value.selected, quiet = false) } }

    fun onPopoverOpened() {
        _ui.update { it.copy(newChange = false, selected = it.selected) }
        dismissToast()
        if (nowSec() - _ui.value.checkedAt > 10) checkNow()
    }

    private suspend fun check(channel: Channel, quiet: Boolean) {
        if (!quiet) _ui.update { it.copy(checking = true) }
        try {
            val entry = withContext(Dispatchers.IO) { feed.fetch(channel) }
            _ui.update { it.copy(feeds = it.feeds + (channel to entry), empty = it.empty - channel, checkedAt = nowSec(), checking = false,
                notice = it.notice?.takeIf { n -> n.kind != NoticeKind.OFFLINE }) }
            if (wasOffline) { wasOffline = false; if (!quiet) showToast(UpdateToast(ToastKind.BACK_ONLINE)) }
            if (channel == installed) onHead(entry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoBuildException) {
            _ui.update { it.copy(empty = it.empty + channel, feeds = it.feeds - channel, checkedAt = nowSec(), checking = false) }
        } catch (e: Exception) {
            wasOffline = true
            _ui.update { it.copy(checking = false, notice = if (quiet) it.notice else Notice(NoticeKind.OFFLINE)) }
        }
    }

    /** A new head on the installed channel: dot, toast, and maybe an automatic update. */
    private fun onHead(entry: FeedEntry) {
        val sha = entry.info.sha
        if (sha == BuildConfig.GIT_SHA || sha == seenHead || _ui.value.progress != null) return
        seenHead = sha
        if (sha in store.flagged) return
        val message = entry.build.changes.firstOrNull()?.message.orEmpty()
        _ui.update { it.copy(newChange = true) }
        if (installed == Channel.EXPERIMENTAL && store.autoUpdate) {
            if (isPlaying()) showToast(UpdateToast(ToastKind.WAITING, shortHash(sha), message), sticky = true)
            else autoCountdown(entry)
        } else if (installed == Channel.EXPERIMENTAL) {
            showToast(UpdateToast(ToastKind.NEW_CHANGE, shortHash(sha), message), sticky = true)
        }
    }

    private fun autoCountdown(entry: FeedEntry) {
        showToast(UpdateToast(ToastKind.AUTO_COUNTDOWN, shortHash(entry.info.sha)), sticky = true)
        toastJob = scope.launch {
            delay(3000)
            _ui.update { it.copy(toast = null) }
            start(entry, quietly = true)
        }
    }

    fun setAutoUpdate(on: Boolean) {
        store.autoUpdate = on
        _ui.update { it.copy(autoUpdate = on) }
    }

    /** The primary button: "Update and restart" or "Switch and restart". */
    fun updateSelected(force: Boolean = false) {
        val entry = _ui.value.feeds[_ui.value.selected] ?: return checkNow()
        if (!force && isPlaying()) { _ui.update { it.copy(confirmPlaying = true) }; return }
        _ui.update { it.copy(confirmPlaying = false) }
        if (force) stopPlayback()
        start(entry, quietly = false)
    }

    fun dismissConfirm() = _ui.update { it.copy(confirmPlaying = false) }

    /** "Save and update" on the waiting toast: stop playback and update. */
    fun stopAndUpdate() { dismissToast(); _ui.value.feeds[installed]?.let { stopPlayback(); start(it, quietly = true) } }

    private fun start(entry: FeedEntry, quietly: Boolean) {
        if (updateJob?.isActive == true) return
        val info = entry.info
        val targetPackage = packageFor(entry.build.channel)
        val message = entry.build.changes.firstOrNull { it.sha == info.sha }?.message ?: entry.build.changes.firstOrNull()?.message.orEmpty()
        val hash = shortHash(info.sha)
        val alreadyThere = targetPackage != context.packageName && installedVersion(targetPackage)?.let { it >= info.run } == true
        updateJob = scope.launch {
            try {
                _ui.update { it.copy(notice = null) }
                if (!alreadyThere) {
                    fun step(i: Int, name: String, detail: String, f: Float, cancellable: Boolean = true) =
                        _ui.update { it.copy(progress = UpdateProgress(info.sha, message, i, 3, name, detail, f, cancellable)) }
                    step(1, STEP_DOWNLOAD, mb(0, info.size), 0f)
                    val file = withContext(Dispatchers.IO) {
                        installer.download(entry.apkUrl, info.sha, info.size) { done, total ->
                            step(1, STEP_DOWNLOAD, mb(done, total), 0.8f * done / total.coerceAtLeast(1))
                        }
                    }
                    step(2, STEP_VERIFY, "SHA-256", 0.8f)
                    withContext(Dispatchers.IO) { installer.verify(file, info.sha256) { step(2, STEP_VERIFY, "SHA-256", 0.8f + 0.15f * it) } }
                    step(3, STEP_RESTART, "", 0.97f, cancellable = false)
                    if (targetPackage == context.packageName) store.savePending(info.sha, pendingNotes(entry))
                    _ui.update { it.copy(restarting = !quietly || targetPackage != context.packageName) }
                    withContext(Dispatchers.IO) { installer.install(file, targetPackage) }
                } else {
                    _ui.update { it.copy(progress = UpdateProgress(info.sha, message, 1, 1, STEP_RESTART, "", 0.97f, false), restarting = true) }
                    openOtherChannel()
                }
            } catch (e: CancellationException) {
                _ui.update { it.copy(progress = null, restarting = false) }
                showToast(UpdateToast(ToastKind.CANCELLED))
            } catch (e: ChecksumException) {
                _ui.update { it.copy(progress = null, restarting = false, notice = Notice(NoticeKind.DOWNLOAD_FAILED, hash)) }
            } catch (e: IOException) {
                wasOffline = true
                _ui.update { it.copy(progress = null, restarting = false, notice = Notice(NoticeKind.OFFLINE)) }
            } catch (e: Exception) {
                _ui.update { it.copy(progress = null, restarting = false, notice = Notice(NoticeKind.INSTALL_FAILED, hash)) }
            }
        }
    }

    fun cancel() { if (_ui.value.progress?.cancellable == true) updateJob?.cancel() }

    /** After a switch is installed (or was already there): open the other channel's app. */
    fun openOtherChannel() {
        val target = packageFor(_ui.value.selected)
        val launch = context.packageManager.getLaunchIntentForPackage(target)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (launch != null) context.startActivity(launch)
        _ui.update { it.copy(progress = null, restarting = false, selected = installed) }
    }

    fun onInstallFailed(aborted: Boolean, message: String?) {
        _ui.update { it.copy(progress = null, restarting = false, notice = if (aborted) null else Notice(NoticeKind.INSTALL_FAILED, shortHash(it.progress?.targetSha ?: ""))) }
        if (aborted) showToast(UpdateToast(ToastKind.CANCELLED))
        android.util.Log.w("Updater", "Install failed: $message")
    }

    fun dismissNotice() = _ui.update { it.copy(notice = null) }

    fun dismissToast() { toastJob?.cancel(); _ui.update { it.copy(toast = null) } }

    private fun showToast(t: UpdateToast, sticky: Boolean = false) {
        toastJob?.cancel()
        _ui.update { it.copy(toast = t) }
        if (!sticky) toastJob = scope.launch { delay(3200); _ui.update { it.copy(toast = null) } }
    }

    private fun pendingNotes(entry: FeedEntry): List<String> =
        (UpdatePlan.pending(installed, BuildConfig.GIT_SHA, BuildConfig.GIT_TIME, entry.build) as? Pending.Update)?.changes
            ?.map(Change::message)?.filter { it.isNotEmpty() }?.take(10).orEmpty()

    private fun packageFor(channel: Channel) = if (channel == Channel.STABLE) BuildConfig.STABLE_PACKAGE else BuildConfig.EXPERIMENTAL_PACKAGE

    private fun installedVersion(pkg: String): Long? = runCatching {
        val info = context.packageManager.getPackageInfo(pkg, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrNull()

    private val STEP_DOWNLOAD get() = context.getString(R.string.update_step_download)
    private val STEP_VERIFY get() = context.getString(R.string.update_step_verify)
    private val STEP_RESTART get() = context.getString(R.string.update_step_restart)
    private fun mb(done: Long, total: Long) = context.getString(R.string.update_mb, done / 1e6, total / 1e6)

    fun isInstalled(channel: Channel) = channel == installed || installedVersion(packageFor(channel)) != null

    companion object {
        private const val HEALTHY_AFTER_MS = 10_000L
        fun nowSec() = System.currentTimeMillis() / 1000
    }
}
