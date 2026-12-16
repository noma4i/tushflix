package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.api.DeviceCode
import pub.kinopub.venomoose.api.Token
import pub.kinopub.venomoose.databinding.ActivityActivateBinding

/**
 * Activation screen. Old app: ActivateActivity (transparent theme, singleTop).
 * Old defect: always showed http://kino.pub/device, ignoring the
 * verification_uri from the API. We prefer the API value and keep the old
 * URL only as a fallback.
 * Flow: device code -> show URL + user_code -> poll -> save tokens ->
 * notify device -> RootActivity.
 */
class ActivateActivity : FragmentActivity() {

    private lateinit var binding: ActivityActivateBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityActivateBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.retryButton.setOnClickListener { startActivation() }
        startActivation()
    }

    private fun startActivation() {
        val app = application as VenomooseApp
        binding.progressBar.visibility = View.VISIBLE
        binding.retryButton.visibility = View.GONE
        binding.statusText.text = getString(R.string.loading)

        lifecycleScope.launch {
            try {
                val deviceCode = app.authRepository.getDeviceCode()
                showCode(deviceCode)
                val token = app.authRepository.pollForToken(
                    deviceCode = deviceCode.code,
                    username = "",
                    interval = deviceCode.interval,
                )
                onActivated(app, token)
            } catch (_: Exception) {
                showError()
            }
        }
    }

    private fun showCode(deviceCode: DeviceCode) {
        val url = deviceCode.verification_uri.takeIf { it.isNotBlank() }
            ?: "http://kino.pub/device"
        binding.statusText.text = getString(R.string.activate_message, url, deviceCode.user_code)
        binding.urlText.text = url
        binding.codeText.text = deviceCode.user_code
        binding.progressBar.visibility = View.GONE
    }

    private suspend fun onActivated(app: VenomooseApp, token: Token) {
        app.apiClient.setAuthToken(token.access_token)
        var deviceId = 0
        try {
            app.apiClient.catalog.notifyDevice(
                title = "Venomoose TV",
                hardware = Build.MODEL,
                software = "Android${Build.VERSION.RELEASE}",
            )
            deviceId = app.apiClient.catalog.getDeviceInfo().device?.id ?: 0
        } catch (_: Exception) {
            // Device notify/info is best effort; tokens are saved either way.
        }
        app.authRepository.saveTokens(token, deviceId)
        startActivity(Intent(this, RootActivity::class.java))
        finish()
    }

    private fun showError() {
        binding.progressBar.visibility = View.GONE
        binding.retryButton.visibility = View.VISIBLE
        binding.statusText.text = getString(R.string.error_server)
    }
}