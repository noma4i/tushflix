package pub.tushflix.update

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.StatFs
import android.os.SystemClock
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
import pub.tushflix.media.reserveBytes
import pub.tushflix.net.Network
import pub.tushflix.ui.PlayerActivity
import java.io.File

private const val TAG = "Updates"
private const val PREFS = "update_settings"
private const val KEY_CHECK_ON_START = "check_on_start"

/** Install result code the system installer screen may add to its answer (not in the SDK stubs). */
private const val EXTRA_INSTALL_RESULT = "android.intent.extra.INSTALL_RESULT"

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

    private val mutableInstallRequest = MutableStateFlow<Intent?>(null)

    /** The system installer screen that waits for a visible activity to start it. */
    val installRequest: StateFlow<Intent?> get() = mutableInstallRequest

    private var downloadJob: Job? = null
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
        val needed = 2 * info.size + reserveBytes(stat.totalBytes)
        send(UpdateEvent.Start(hasSpace(stat.availableBytes, stat.totalBytes, info.size), needed))
    }

    /** U7: "Check now" found [info]: the window opens and the download starts, no second press. */
    fun begin(info: UpdateInfo) {
        send(UpdateEvent.Found(info))
        start()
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
        // U4b: every step start and end with the facts of its line.
        stepChanges(old, new).forEach { Log.i(TAG, "step ${it.step} ${it.status} ${it.fact}") }
        if (needsDownloadJob(old) && !needsDownloadJob(new)) downloadJob?.cancel()
        if (old !is UpdateState.Downloading && new is UpdateState.Downloading) download(new.info)
        if (old !is UpdateState.HandingOver && new is UpdateState.HandingOver) requestInstaller()
        if (!installerRuns(new)) mutableInstallRequest.value = null
    }

    private fun download(info: UpdateInfo) {
        val previous = downloadJob
        downloadJob = scope.launch {
            // One file at a time: the last run has removed its file before this one starts.
            previous?.cancelAndJoin()
            cleanJob?.join()
            val meter = Throughput()
            try {
                val result = client.download(info, dir) { bytes ->
                    val now = SystemClock.elapsedRealtime()
                    scope.launch { send(UpdateEvent.Progress(bytes, meter.add(now, bytes))) }
                }
                when (result) {
                    is DownloadResult.Failed -> send(UpdateEvent.DownloadFailed(result.failure, result.detail))
                    is DownloadResult.Done -> {
                        // The checksum matched inside the download: step 2 starts with that fact.
                        send(UpdateEvent.Downloaded)
                        val accepted = withContext(Dispatchers.IO) {
                            installer.accepts(result.file).also { if (!it) result.file.delete() }
                        }
                        send(
                            if (accepted) UpdateEvent.Verified(installer.mayInstall())
                            else UpdateEvent.DownloadFailed(Failure.IDENTITY),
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

    /** Step 3: the request for the system installer screen waits for the visible Home to start it. */
    private fun requestInstaller() {
        val file = dir.listFiles()?.singleOrNull()
        if (file == null) {
            Log.w(TAG, "installer: no downloaded file")
            send(UpdateEvent.InstallFailed())
            return
        }
        mutableInstallRequest.value = installer.installIntent(file)
    }

    /** The visible Home started the system installer screen: step 4 shows it. */
    fun installerStarted(taskId: Int) {
        mutableInstallRequest.value = null
        Log.i(TAG, "installer: started in task $taskId")
        send(UpdateEvent.ConfirmOpened)
    }

    /** U6a: the answer of the system installer screen ([data] carries `EXTRA_INSTALL_RESULT`). */
    fun onInstallerResult(resultCode: Int, data: Intent?) {
        val code = data?.getIntExtra(EXTRA_INSTALL_RESULT, 0)?.toLong() ?: 0L
        Log.i(TAG, "installer: result $resultCode code $code")
        when (installerResult(resultCode)) {
            InstallerResult.DONE -> Unit
            InstallerResult.REFUSED -> send(UpdateEvent.InstallRefused)
            InstallerResult.FAILED -> send(UpdateEvent.InstallFailed(code))
        }
    }
}
