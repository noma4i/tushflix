package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.BuildConfig
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings: account name, subscription status, app version, logout.
 */
class SettingsActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<TextView>(R.id.screen_title).setText(R.string.settings_title)

        val userRow = findViewById<TextView>(R.id.settings_user)
        val subRow = findViewById<TextView>(R.id.settings_subscription)
        findViewById<TextView>(R.id.settings_version).text =
            getString(R.string.settings_version, BuildConfig.VERSION_NAME)

        findViewById<Button>(R.id.settings_logout).setOnClickListener {
            val app = application as VenomooseApp
            app.authRepository.clearTokens()
            startActivity(Intent(this, ActivateActivity::class.java))
            finish()
        }

        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val user = app.apiClient.catalog.getUser().user
                val name = user?.profile?.name?.takeIf { it.isNotBlank() } ?: user?.username.orEmpty()
                userRow.text = getString(R.string.settings_user, name)
                val sub = user?.subscription
                val endTime = sub?.endTime ?: 0L
                subRow.text = when {
                    sub?.active != true -> getString(R.string.settings_sub_none)
                    endTime > 0 -> getString(
                        R.string.settings_sub_active,
                        SimpleDateFormat("dd.MM.yyyy", Locale.US).format(Date(endTime * 1000)),
                    )
                    else -> getString(R.string.settings_sub_active_plain)
                }
            } catch (_: Exception) {
                userRow.setText(R.string.error_server)
                subRow.setText(R.string.error_server)
            }
        }
    }
}