package pub.tushflix.remote

import android.app.Activity
import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pub.tushflix.TushflixApp
import pub.tushflix.data.TokenStore
import pub.tushflix.net.Network

/** Builds the remote of the app: it follows the foreground state and tracks the resumed screen. */
fun startRemote(app: TushflixApp): RemoteLink {
    val screens = ResumedScreen()
    val handler = Handler(HandlerThread("tushflix-remote").apply { start() }.looper)
    val link = RemoteLink(
        store = RemoteStore(TokenStore(app, RemoteStore.PREFS)),
        requests = RemoteRequests(AppRemoteData(app) { screens.current }),
        tvName = Build.MODEL,
        sessionValid = { !app.authRepository.getAccessToken().isNullOrEmpty() },
        connector = { request, listener -> Network.client.newWebSocket(request, listener) },
        control = { handler.post(it) },
        scheduler = { delayMs, task ->
            val runnable = Runnable(task)
            handler.postDelayed(runnable, delayMs)
            val cancel = { handler.removeCallbacks(runnable) }
            cancel
        },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }),
    )
    watchNetwork(app, link)
    // A screen resumes after activation and after logout: the link reads the session again.
    screens.onResumed = link::refresh
    app.registerActivityLifecycleCallbacks(screens)
    ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = link.setForeground(true)

        override fun onStop(owner: LifecycleOwner) = link.setForeground(false)
    })
    return link
}

/** Tells [link] about each new default network; below API 24 about each network with internet. */
private fun watchNetwork(app: Application, link: RemoteLink) {
    val callback = object : ConnectivityManager.NetworkCallback() {
        // The link moves the call to its own thread.
        override fun onAvailable(network: android.net.Network) = link.networkChanged(network)
    }
    // Without the callback the heartbeat still finds a dead socket.
    runCatching {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            manager.registerDefaultNetworkCallback(callback)
        } else {
            val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
            manager.registerNetworkCallback(request, callback)
        }
    }
}

/** The resumed activity: the screen that can start the player. */
private class ResumedScreen : Application.ActivityLifecycleCallbacks {

    @Volatile
    var current: Activity? = null
        private set

    var onResumed: () -> Unit = {}

    override fun onActivityResumed(activity: Activity) {
        current = activity
        onResumed()
    }

    override fun onActivityStopped(activity: Activity) {
        if (current === activity) current = null
    }

    override fun onActivityDestroyed(activity: Activity) = onActivityStopped(activity)

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
