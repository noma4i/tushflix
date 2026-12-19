package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import pub.tushflix.BuildConfig
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.DeviceSettings
import pub.tushflix.model.SettingOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings: account name, subscription status, device settings from the server,
 * app version, unlink and logout.
 */
private const val TAG = "TushflixSettings"

class SettingsActivity : FragmentActivity() {

    /** The 7 values the server takes in one POST. */
    private data class Values(
        val ssl: Int,
        val hevc: Int,
        val hdr: Int,
        val k4: Int,
        val mixed: Int,
        val streaming: Int,
        val location: Int,
    )

    private data class Choice(val id: Int, val label: String, val selected: Boolean)

    private class ToggleRow(
        val view: View,
        val read: (DeviceSettings) -> SettingOption?,
        val with: (Values, Int) -> Values,
    )

    private class ListRow(
        val view: View,
        val label: (DeviceSettings) -> String,
        val choices: (DeviceSettings) -> List<Choice>,
        val with: (Values, Int) -> Values,
    )

    private var deviceId = 0
    private var settings: DeviceSettings? = null
    private var busy = false
    private val toggles = mutableListOf<ToggleRow>()
    private val lists = mutableListOf<ListRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<TextView>(R.id.screen_title).setText(R.string.settings_title)

        val userRow = findViewById<TextView>(R.id.settings_user)
        val subRow = findViewById<TextView>(R.id.settings_subscription)
        findViewById<TextView>(R.id.settings_version).text =
            getString(R.string.settings_version, BuildConfig.VERSION_NAME)

        findViewById<Button>(R.id.settings_logout).setOnClickListener { leaveToActivation() }
        findViewById<View>(R.id.settings_unlink).setOnClickListener { confirmUnlink() }

        val app = application as TushflixApp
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
        lifecycleScope.launch { loadDevice() }
    }

    private suspend fun loadDevice() {
        val app = application as TushflixApp
        try {
            val device = app.apiClient.catalog.getDeviceInfo().device
            if (device == null) {
                Log.e(TAG, "device/info: device is null")
                return
            }
            val loaded = device.settings
            if (loaded == null) {
                Log.e(TAG, "device/info: settings is null")
                return
            }
            deviceId = device.id ?: 0
            buildRows()
            settings = loaded
            bind()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "loadDevice failed", e)
            Toast.makeText(this, R.string.error_server, Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildRows() {
        val container = findViewById<android.view.ViewGroup>(R.id.settings_device_rows)
        container.removeAllViews()
        toggles.clear()
        lists.clear()
        val inflater = LayoutInflater.from(this)

        fun toggle(read: (DeviceSettings) -> SettingOption?, with: (Values, Int) -> Values) {
            val view = inflater.inflate(R.layout.settings_toggle_row, container, false)
            val row = ToggleRow(view, read, with)
            view.setOnClickListener { onToggle(row) }
            container.addView(view)
            toggles += row
        }

        fun list(
            label: (DeviceSettings) -> String,
            choices: (DeviceSettings) -> List<Choice>,
            with: (Values, Int) -> Values,
        ) {
            val view = inflater.inflate(R.layout.settings_list_row, container, false)
            val row = ListRow(view, label, choices, with)
            view.setOnClickListener { onList(row) }
            container.addView(view)
            lists += row
        }

        toggle({ it.supportSsl }) { v, x -> v.copy(ssl = x) }
        toggle({ it.supportHevc }) { v, x -> v.copy(hevc = x) }
        toggle({ it.supportHdr }) { v, x -> v.copy(hdr = x) }
        toggle({ it.support4k }) { v, x -> v.copy(k4 = x) }
        toggle({ it.mixedPlaylist }) { v, x -> v.copy(mixed = x) }
        list(
            { it.serverLocation?.label.orEmpty() },
            { s -> s.serverLocation?.value.orEmpty().map { Choice(it.id ?: 0, it.label.orEmpty(), (it.selected ?: 0) == 1) } },
        ) { v, x -> v.copy(location = x) }
        list(
            { it.streamingType?.label.orEmpty() },
            { s -> s.streamingType?.value.orEmpty().mapNotNull { parseChoice(it) } },
        ) { v, x -> v.copy(streaming = x) }
    }

    private fun parseChoice(element: JsonElement): Choice? {
        val obj = element as? JsonObject ?: return null
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return null
        val label = obj["label"]?.jsonPrimitive?.content.orEmpty()
        val flag = obj["selected"]?.jsonPrimitive
        val selected = (flag?.intOrNull ?: if (flag?.booleanOrNull == true) 1 else 0) == 1
        return Choice(id, label, selected)
    }

    private fun bind() {
        val s = settings ?: return
        for (row in toggles) {
            val option = row.read(s)
            row.view.findViewById<TextView>(R.id.row_label).text = option?.label.orEmpty()
            row.view.findViewById<TextView>(R.id.row_value).setText(
                if (option?.value == 1) R.string.settings_on else R.string.settings_off,
            )
        }
        for (row in lists) {
            row.view.findViewById<TextView>(R.id.row_label).text = row.label(s)
            row.view.findViewById<TextView>(R.id.row_value).text =
                row.choices(s).firstOrNull { it.selected }?.label.orEmpty()
        }
    }

    private fun currentValues(s: DeviceSettings) = Values(
        ssl = s.supportSsl?.value ?: 0,
        hevc = s.supportHevc?.value ?: 0,
        hdr = s.supportHdr?.value ?: 0,
        k4 = s.support4k?.value ?: 0,
        mixed = s.mixedPlaylist?.value ?: 0,
        streaming = lists.getOrNull(1)?.choices?.invoke(s)?.firstOrNull { it.selected }?.id ?: 0,
        location = lists.getOrNull(0)?.choices?.invoke(s)?.firstOrNull { it.selected }?.id ?: 0,
    )

    private fun onToggle(row: ToggleRow) {
        val s = settings ?: return
        val now = row.read(s)?.value ?: 0
        apply(row.with(currentValues(s), if (now == 1) 0 else 1))
    }

    private fun onList(row: ListRow) {
        val s = settings ?: return
        val choices = row.choices(s)
        if (choices.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(row.label(s))
            .setSingleChoiceItems(
                choices.map { it.label }.toTypedArray(),
                choices.indexOfFirst { it.selected },
            ) { dialog, which ->
                dialog.dismiss()
                apply(row.with(currentValues(s), choices[which].id))
            }
            .show()
    }

    /** Posts all 7 values. Failure keeps the previous state on screen and shows a toast. */
    private fun apply(values: Values) {
        if (busy) return
        busy = true
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                val answer = app.apiClient.catalog.updateDeviceSettings(
                    id = deviceId,
                    supportSsl = values.ssl,
                    supportHevc = values.hevc,
                    supportHdr = values.hdr,
                    support4k = values.k4,
                    mixedPlaylist = values.mixed,
                    streamingType = values.streaming,
                    serverLocation = values.location,
                )
                settings = answer.settings ?: error("no settings in answer")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "updateDeviceSettings failed", e)
                Toast.makeText(this@SettingsActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
                bind()
            }
        }
    }

    private fun confirmUnlink() {
        AlertDialog.Builder(this)
            .setMessage(R.string.settings_unlink_confirm)
            .setPositiveButton(R.string.settings_unlink_yes) { _, _ -> unlink() }
            .setNegativeButton(R.string.settings_cancel, null)
            .show()
    }

    private fun unlink() {
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                app.apiClient.catalog.unlinkDevice()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@SettingsActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
                return@launch
            }
            leaveToActivation()
        }
    }

    private fun leaveToActivation() {
        val app = application as TushflixApp
        app.authRepository.clearTokens()
        startActivity(Intent(this, ActivateActivity::class.java))
        finish()
    }
}
