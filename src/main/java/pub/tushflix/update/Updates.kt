package pub.tushflix.update

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Bundle
import android.os.StatFs
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.BuildConfig
import pub.tushflix.api.ApiClient
import pub.tushflix.net.Network
import pub.tushflix.ui.PlayerActivity
import java.io.File

private const val TAG = "Updates"
private const val PREFS = "update_settings"
private const val KEY_CHECK_ON_START = "check_on_start"

/**
 * The update of the whole process: owns the window state and runs what a state asks for
 * (download, install). Main thread only.
 */
class Updates(private val app: Application) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client by lazy { UpdateClient(Network.client, ApiClient.json) }
    private val installer = UpdateInstaller(app)
    private val dir get() = File(app.cacheDir, "update")
    private val prefs by lazy { app.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Hidden)
    val state: StateFlow<UpdateState> get() = mutableState

    private var downloadJob: Job? = null
    private var installJob: Job? = null
    private var checkJob: Job? = null
    private var cleanJob: Job? = null

    var checkOnStart: Boolean
        get() = prefs.getBoolean(KEY_CHECK_ON_START, true)
        set(value) = prefs.edit().putBoolean(KEY_CHECK_ON_START, value).apply()

    /** App start: drops the files and sessions of the last run, watches for a video. */
    fun open() {
        cleanJob = scope.launch(Dispatchers.IO) {
            dir.deleteRecursively()
            installer.abandonAll()
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (activity is PlayerActivity) send(UpdateEvent.VideoStarted)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** U1, U3: one check per start of Home; a failure shows nothing. */
    fun onHomeStart() {
        if (!checkOnStart || checkJob?.isActive == true) return
        checkJob = scope.launch {
            val result = checkNow()
            if (result is CheckResult.Newer) send(UpdateEvent.Found(result.info))
        }
    }

    suspend fun checkNow(): CheckResult = client.check(BuildConfig.VERSION_CODE, BuildConfig.DEBUG)

    /** "Update" or "Retry" of the window. */
    fun start() {
        val info = (mutableState.value as? UpdateState.Shown)?.info ?: return
        val stat = StatFs(app.cacheDir.absolutePath)
        send(UpdateEvent.Start(hasSpace(stat.availableBytes, stat.totalBytes, info.size)))
    }

    /** Home is in front again: the permission screen may be done. */
    fun onReturn() = send(UpdateEvent.PermissionReturned(installer.mayInstall()))

    /** Spec 10 M3.10, low space: the next download waits for the removal. */
    fun dropFile() {
        if (!mayDropFile(mutableState.value)) return
        val previous = cleanJob
        cleanJob = scope.launch(Dispatchers.IO) {
            previous?.join()
            dir.deleteRecursively()
        }
    }

    fun send(event: UpdateEvent) {
        val old = mutableState.value
        val new = reduce(old, event)
        if (new == old) return
        mutableState.value = new
        if (old is UpdateState.Downloading && new !is UpdateState.Downloading) downloadJob?.cancel()
        if (old !is UpdateState.Downloading && new is UpdateState.Downloading) download(new.info)
        if (old !is UpdateState.Installing && new is UpdateState.Installing) install()
        if (old is UpdateState.Installing && new is UpdateState.Hidden) cancelInstall()
    }

    private fun download(info: UpdateInfo) {
        val previous = downloadJob
        downloadJob = scope.launch {
            // One file at a time: the last run has removed its file before this one starts.
            previous?.cancelAndJoin()
            cleanJob?.join()
            try {
                val result = client.download(info, dir) { bytes ->
                    scope.launch { send(UpdateEvent.Progress(bytes)) }
                }
                when (result) {
                    is DownloadResult.Failed -> send(UpdateEvent.DownloadFailed(result.failure))
                    is DownloadResult.Done -> {
                        val accepted = withContext(Dispatchers.IO) {
                            installer.accepts(result.file).also { if (!it) result.file.delete() }
                        }
                        send(
                            if (accepted) UpdateEvent.Downloaded(installer.mayInstall())
                            else UpdateEvent.DownloadFailed(Failure.CORRUPT),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                send(UpdateEvent.DownloadFailed(Failure.NETWORK))
            }
        }
    }

    private fun install() {
        installJob = scope.launch {
            try {
                val file = dir.listFiles()?.singleOrNull() ?: error("no downloaded file")
                installer.install(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "install failed", e)
                send(UpdateEvent.InstallFailed)
            }
        }
    }

    private fun cancelInstall() {
        installJob?.cancel()
        scope.launch(Dispatchers.IO) { installer.abandonAll() }
    }

    internal fun onInstallStatus(sessionId: Int, status: Int, confirm: Intent?) {
        if (sessionId != installer.sessionId || mutableState.value !is UpdateState.Installing) return
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                if (confirm != null) {
                    app.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    send(UpdateEvent.InstallFailed)
                }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> send(UpdateEvent.InstallRefused)
            else -> send(UpdateEvent.InstallFailed)
        }
    }
}
