package pub.tushflix.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import pub.tushflix.data.Prefetch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.api.DeviceCode
import pub.tushflix.api.Token
import pub.tushflix.databinding.ActivityActivateBinding
import pub.tushflix.tvhome.HomeChannelsWorker

/**
 * Activation screen (singleTop). Device code flow: show URL + user_code,
 * poll for the token, save tokens, notify the device, open RootActivity.
 * A code that ended is replaced by the next one; the error state is only for
 * a failed request for a code.
 * The API verification_uri is preferred; the fixed kino.pub/device URL is
 * only a fallback.
 */
class ActivateActivity : TushflixActivity() {

    private lateinit var binding: ActivityActivateBinding
    private var countdown: Job? = null
    private var activation: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityActivateBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.retryButton.setOnClickListener { startActivation() }
        startActivation()
    }

    /**
     * Starts the only activation loop (a running one is cancelled): request a code, show it, poll it
     * to its end, repeat. The 2nd and later requests wait until the screen is at least STARTED.
     * A failed request for a code ends the loop with the error state.
     */
    private fun startActivation() {
        val app = application as TushflixApp
        countdown?.cancel()
        binding.codeRow.removeAllViews()
        binding.instructionText.text = ""
        binding.expiresText.text = ""
        binding.progressBar.visibility = View.VISIBLE
        binding.retryButton.visibility = View.GONE
        binding.statusText.text = getString(R.string.loading)

        activation?.cancel()
        activation = lifecycleScope.launch {
            var token: Token? = null
            var firstRound = true
            while (token == null) {
                if (!firstRound) lifecycle.withStarted {}
                firstRound = false
                val deviceCode = try {
                    app.authRepository.getDeviceCode()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    showError()
                    return@launch
                }
                showCode(deviceCode)
                token = app.authRepository.pollForToken(deviceCode, username = "")
            }
            onActivated(app, token)
        }
    }

    private fun showCode(deviceCode: DeviceCode) {
        val url = deviceCode.verification_uri.takeIf { it.isNotBlank() }
            ?: "http://kino.pub/device"
        binding.statusText.text = ""
        binding.instructionText.text = instructionText(url)
        buildCodeBoxes(deviceCode.user_code)
        binding.progressBar.visibility = View.GONE
        startCountdown(deviceCode.expires_in)
    }

    /** Instruction line: URL without scheme, white and bold; the rest keeps the muted view color. */
    private fun instructionText(url: String): SpannableString {
        val host = url.substringAfter("://")
        val text = getString(R.string.activate_instruction, host)
        val start = text.indexOf(host)
        return SpannableString(text).apply {
            if (start < 0) return@apply
            val end = start + host.length
            setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(
                ForegroundColorSpan(ContextCompat.getColor(this@ActivateActivity, R.color.tushflix_focused)),
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }

    /** One tall translucent box per code character (W3.3); a new code fades in over 200 ms. */
    private fun buildCodeBoxes(code: String) {
        val density = resources.displayMetrics.density
        binding.codeRow.removeAllViews()
        code.forEachIndexed { index, char ->
            val box = TextView(this).apply {
                text = char.toString()
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.tushflix_focused))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, CODE_CHAR_SP)
                setBackgroundResource(R.drawable.code_box_bg)
                layoutParams = LinearLayout.LayoutParams(
                    (CODE_BOX_WIDTH_DP * density).toInt(),
                    (CODE_BOX_HEIGHT_DP * density).toInt(),
                ).apply { if (index > 0) marginStart = (CODE_GAP_DP * density).toInt() }
            }
            binding.codeRow.addView(box)
        }
        binding.codeRow.alpha = 0f
        binding.codeRow.animate().alpha(1f).setDuration(FADE_MS).start()
    }

    /** Countdown text m:ss (string activate_expires), counting down from the server expires_in. */
    private fun startCountdown(expiresInSeconds: Int) {
        countdown?.cancel()
        countdown = lifecycleScope.launch {
            var left = expiresInSeconds
            while (left >= 0) {
                binding.expiresText.text = getString(
                    R.string.activate_expires,
                    String.format(Locale.US, "%d:%02d", left / 60, left % 60),
                )
                delay(1000L)
                left--
            }
        }
    }

    private suspend fun onActivated(app: TushflixApp, token: Token) {
        app.apiClient.setAuthToken(token.access_token)
        var deviceId = 0
        try {
            app.apiClient.catalog.notifyDevice(
                title = "Tushflix TV",
                hardware = Build.MODEL,
                software = "Android${Build.VERSION.RELEASE}",
            )
            deviceId = app.apiClient.catalog.getDeviceInfo().device?.id ?: 0
        } catch (_: Exception) {
            // Device notify/info is best effort; tokens are saved either way.
        }
        app.authRepository.saveTokens(token, deviceId)
        // Prefetch publishes the home screen rows when the lists are in; the job keeps them fresh.
        Prefetch.start(app)
        HomeChannelsWorker.schedule(app)
        startActivity(Intent(this, RootActivity::class.java))
        finish()
    }

    /** No code, instruction or countdown; the focused retry button repeats on the first OK press. */
    private fun showError() {
        countdown?.cancel()
        binding.codeRow.removeAllViews()
        binding.instructionText.text = ""
        binding.expiresText.text = ""
        binding.progressBar.visibility = View.GONE
        binding.retryButton.visibility = View.VISIBLE
        binding.retryButton.requestFocus()
        binding.statusText.text = getString(R.string.error_server)
    }

    private companion object {
        const val CODE_BOX_WIDTH_DP = 52
        const val CODE_BOX_HEIGHT_DP = 90
        const val CODE_GAP_DP = 10
        const val CODE_CHAR_SP = 44f
        const val FADE_MS = 200L
    }
}