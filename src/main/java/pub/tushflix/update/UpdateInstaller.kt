package pub.tushflix.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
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
private const val APK_MIME = "application/vnd.android.package-archive"

/** Checks the downloaded file against this app and builds the request for the system installer screen (U6). */
internal class UpdateInstaller(private val context: Context) {

    private val packages get() = context.packageManager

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

    /**
     * U6a: the full system installer screen for the checked [file]. Without `EXTRA_RETURN_RESULT` the
     * system shows its own success screen ("Open") and its own failure dialog; success replaces this
     * app, so the activity result reaches the visible activity that starts it only for "Cancel" or a
     * failure the system already showed. The file is shared by a content uri of the `update` provider
     * (cache/update only).
     */
    @Suppress("DEPRECATION")
    fun installIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.update", file)
        return Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
    }

    /**
     * Drops every install session of this app: builds before the system installer screen copied the APK
     * into sessions, and one that was never finished still holds a copy on disk.
     */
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
