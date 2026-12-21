package pub.tushflix.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import pub.tushflix.TushflixApp
import java.io.File
import java.security.MessageDigest

/** What the system knows about one APK. */
data class ApkIdentity(val packageName: String, val versionCode: Long, val certificates: Set<String>)

/** U5: the same package, the same signing certificate and a greater version. */
fun acceptsApk(installed: ApkIdentity, file: ApkIdentity?): Boolean =
    file != null &&
        file.packageName == installed.packageName &&
        file.certificates.isNotEmpty() &&
        file.certificates == installed.certificates &&
        file.versionCode > installed.versionCode

private const val TAG = "UpdateInstaller"
private const val ENTRY_NAME = "base.apk"

/** Checks the downloaded file against this app and hands it to a `PackageInstaller` session (U6). */
internal class UpdateInstaller(private val context: Context) {

    private val packages get() = context.packageManager

    /** The session of the install under way. */
    @Volatile
    var sessionId = -1
        private set

    fun mayInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packages.canRequestPackageInstalls()

    fun accepts(file: File): Boolean {
        val installed = identity(packages.getPackageInfo(context.packageName, SIGNATURE_FLAGS)) ?: return false
        val archive = packages.getPackageArchiveInfo(file.absolutePath, SIGNATURE_FLAGS)
        return acceptsApk(installed, archive?.let(::identity))
    }

    @Suppress("DEPRECATION")
    private fun identity(info: PackageInfo): ApkIdentity? {
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners ?: info.signatures
        } else {
            info.signatures
        } ?: return null
        val certificates = signers.map { signer ->
            MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        return ApkIdentity(info.packageName, code, certificates)
    }

    /** Copies [file] into a session and commits it; the answer comes to [InstallStatusReceiver]. */
    suspend fun install(file: File) = withContext(Dispatchers.IO) {
        abandonAll()
        val installer = packages.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(file.length())
        val id = installer.createSession(params)
        sessionId = id
        var committed = false
        try {
            installer.openSession(id).use { session ->
                session.openWrite(ENTRY_NAME, 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                // A cancel during the copy stops before the system is asked.
                ensureActive()
                session.commit(statusIntent(id).intentSender)
                committed = true
            }
        } finally {
            if (!committed) abandon(id)
        }
    }

    private fun statusIntent(id: Int): PendingIntent {
        // The installer adds its extras, so the intent is mutable; it names our own receiver.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, InstallStatusReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
    }

    /** Drops every session of this app: each holds a copy of the APK on disk. */
    fun abandonAll() {
        packages.packageInstaller.mySessions.forEach { abandon(it.sessionId) }
    }

    private fun abandon(id: Int) {
        try {
            packages.packageInstaller.abandonSession(id)
        } catch (e: SecurityException) {
            // The session is already gone.
            Log.d(TAG, "abandon $id: ${e.message}")
        }
    }

    private companion object {
        @Suppress("DEPRECATION")
        val SIGNATURE_FLAGS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }
    }
}

/** Status of the install session (not exported). */
class InstallStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val updates = (context.applicationContext as TushflixApp).updates
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        @Suppress("DEPRECATION")
        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        updates.onInstallStatus(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1), status, confirm)
    }
}
