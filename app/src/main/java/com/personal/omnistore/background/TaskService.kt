package com.personal.omnistore.background

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.personal.omnistore.AppContainer
import com.personal.omnistore.OmniApp
import com.personal.omnistore.core.Errors
import com.personal.omnistore.core.Retry
import com.personal.omnistore.core.UpdateStatus
import com.personal.omnistore.core.Versions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Foreground service that keeps the app alive while it installs or checks for updates. */
class TaskService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val titles = ConcurrentHashMap<String, String>()
    private val lastNotified = AtomicLong(0)

    /** Only touched on the main thread. */
    private val jobs = mutableMapOf<String, Job>()
    private var wakeLock: PowerManager.WakeLock? = null

    private val container: AppContainer get() = (application as OmniApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) {
            container.scheduler.resumeLater()
            stopSelf()
            return START_NOT_STICKY
        }
        keepAwake()
        val key = intent?.getStringExtra(EXTRA_KEY)
        // A null intent means Android restarted the service after killing it.
        when (intent?.action ?: ACTION_RESUME) {
            ACTION_INSTALL -> if (key != null && key !in jobs) {
                container.queue.add(key, intent?.getStringExtra(EXTRA_CHOICE))
                install(key)
            }
            ACTION_INSPECT -> if (key != null) inspect(key)
            ACTION_UPDATE_ALL -> updateAll()
            ACTION_CANCEL -> if (key != null) cancelInstall(key)
            ACTION_CHECK -> check(intent?.getBooleanExtra(EXTRA_MANUAL, false) == true)
            ACTION_SAVE -> if (key != null) save(key, intent?.getStringExtra(EXTRA_CHOICE))
            ACTION_CANCEL_SAVE -> if (key != null) jobs[saveId(key)]?.cancel()
            ACTION_RESUME -> container.queue.keys.value.forEach(::install)
        }
        stopIfIdle()
        return START_STICKY
    }

    private fun goForeground(): Boolean = runCatching {
        val notification = container.notifications.progress("Working")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(Notifications.PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(Notifications.PROGRESS_ID, notification)
        }
    }.isSuccess

    private fun keepAwake() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OmniStore:tasks").apply {
            setReferenceCounted(false)
            acquire(MAX_AWAKE_MS)
        }
    }

    private fun launchTask(id: String, block: suspend () -> Unit) {
        if (id in jobs) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                jobs.remove(id)
                titles.remove(id)
                container.setBusy(id, null)
                stopIfIdle()
            }
        }
        jobs[id] = job
        job.start()
    }

    /** Called from several downloads at once, so the notification lists them all and is refreshed gently. */
    private fun progress(id: String, title: String, text: String) {
        titles[id] = title
        container.setBusy(id, text)
        val now = SystemClock.elapsedRealtime()
        val last = lastNotified.get()
        if (now - last < NOTIFY_EVERY_MS || !lastNotified.compareAndSet(last, now)) return
        val lines = container.busy.value.mapNotNull { (task, state) -> titles[task]?.let { "$it: $state" } }
        container.notifications.showProgress(lines.joinToString("\n").ifEmpty { "$title: $text" })
    }

    private fun install(key: String) = launchTask(key) {
        val app = container.tracked.find(key)
        if (app == null) {
            container.queue.remove(key)
            return@launchTask
        }
        container.setBusy(key, "Starting")
        try {
            val choice = container.queue.choice(key)
            withContext(Dispatchers.IO) { container.install(app, choice) { progress(key, app.title, it) } }
            // Look again so the update count reflects what is now installed.
            try {
                container.check(app.ref)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
            container.queue.remove(key)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            val reason = error.message ?: Errors.detail(error)
            val text = if (Retry.isTransient(error)) {
                container.scheduler.resumeLater()
                "${app.title}: download paused, retrying in an hour. $reason"
            } else {
                container.queue.remove(key)
                "${app.title}: $reason"
            }
            container.report(text)
            container.notifications.installResult(key, text)
        }
    }

    /** The "Update all" notification button: queues every update the nightly check reported. */
    private fun updateAll() {
        container.notifications.clearUpdates()
        container.tracked.apps.value
            .filter { !it.excluded && Versions.status(it, it.packageName?.let(container.installed::info)) == UpdateStatus.UPDATE_AVAILABLE }
            .forEach {
                if (it.ref.key !in jobs) {
                    container.queue.add(it.ref.key)
                    install(it.ref.key)
                }
            }
    }

    private fun inspect(key: String) = launchTask(key) {
        val app = container.appFor(key) ?: return@launchTask
        try {
            withContext(Dispatchers.IO) { container.inspect(app) { progress(key, app.title, it) } }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            container.report("${app.title}: ${error.message ?: Errors.detail(error)}")
        }
    }

    private fun cancelInstall(key: String) {
        container.queue.remove(key)
        val running = jobs[key]
        if (running == null) {
            container.deleteDownloads(key)
        } else {
            running.invokeOnCompletion { container.deleteDownloads(key) }
            running.cancel()
        }
    }

    private fun save(key: String, choice: String?) {
        val id = saveId(key)
        launchTask(id) {
            val app = container.appFor(key) ?: return@launchTask
            try {
                withContext(Dispatchers.IO) { container.save(app, choice, id) { progress(id, app.title, it) } }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val text = "${app.title}: download failed. ${error.message ?: Errors.detail(error)}"
                container.report(text)
                container.notifications.installResult(id, text)
            }
        }
    }

    private fun check(manual: Boolean) = launchTask(AppContainer.CHECK_ALL) {
        try {
            withContext(Dispatchers.IO) {
                container.runCheck(manual) { progress(AppContainer.CHECK_ALL, "Update check", it) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            val reason = error.message ?: Errors.detail(error)
            container.scheduler.checkFinished(false, "Check failed, retrying in an hour. $reason")
        }
    }

    private fun stopIfIdle() {
        if (jobs.isNotEmpty()) return
        wakeLock?.takeIf { it.isHeld }?.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15 limits how long this kind of service may run each day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        container.scheduler.resumeLater()
        scope.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        const val ACTION_INSTALL = "install"
        const val ACTION_CANCEL = "cancel"
        const val ACTION_CHECK = "check"
        const val ACTION_RESUME = "resume"
        const val ACTION_SAVE = "save"
        const val ACTION_INSPECT = "inspect"
        const val ACTION_UPDATE_ALL = "update-all"
        const val ACTION_CANCEL_SAVE = "cancel-save"
        private const val EXTRA_KEY = "key"
        private const val EXTRA_CHOICE = "choice"
        private const val EXTRA_MANUAL = "manual"

        fun saveId(key: String) = "save:$key"
        private const val MAX_AWAKE_MS = 6 * 60 * 60 * 1000L
        private const val NOTIFY_EVERY_MS = 500L

        fun start(
            context: Context,
            action: String,
            key: String? = null,
            choice: String? = null,
            manual: Boolean = false,
        ) {
            val intent = Intent(context, TaskService::class.java)
                .setAction(action)
                .putExtra(EXTRA_KEY, key)
                .putExtra(EXTRA_CHOICE, choice)
                .putExtra(EXTRA_MANUAL, manual)
            val container = (context.applicationContext as OmniApp).container
            runCatching { context.startForegroundService(intent) }.onFailure {
                container.scheduler.resumeLater()
                container.report("Android did not allow the background task to start: ${it.message}")
            }
        }
    }
}
