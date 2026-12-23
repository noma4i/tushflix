package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.os.StatFs
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.noma4i.dblayer.models.ListEntry
import com.noma4i.medialayer.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import pub.tushflix.BuildConfig
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.model.Device
import pub.tushflix.model.DeviceSettings
import pub.tushflix.model.SettingOption
import pub.tushflix.media.CacheLimits
import pub.tushflix.media.CacheMode
import pub.tushflix.media.CacheSettings
import pub.tushflix.media.MB
import pub.tushflix.media.MediaLayerSetup
import pub.tushflix.media.autoLimits
import pub.tushflix.media.ceilings
import pub.tushflix.media.changeStreamSettings
import pub.tushflix.media.resetStreamCache
import pub.tushflix.media.effectiveLimits
import pub.tushflix.media.fillFraction
import pub.tushflix.media.formatSize
import pub.tushflix.media.policyFreeBytes
import pub.tushflix.media.stepMb
import pub.tushflix.model.User
import pub.tushflix.tvhome.HomeChannelsSync
import pub.tushflix.ui.components.ChoiceDialog
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel
import pub.tushflix.ui.components.SliderRow
import pub.tushflix.ui.components.SliderRowModel
import pub.tushflix.ui.components.Trailing
import pub.tushflix.ui.components.expandVisible
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings: account name, subscription status, device settings from the server,
 * app version, unlink and logout.
 */
private const val TAG = "TushflixSettings"
private const val USER_KEY = Prefetch.USER_KEY
private const val DEVICE_KEY = Prefetch.DEVICE_KEY
private const val TOGGLE_COUNT = 5
private const val MODE_ROW_KEY = 100

/** Toggle row: server label, on/off switch at the right edge. */
internal fun toggleModel(key: Int, label: String, on: Boolean) =
    ListRowModel(key = key, title = label, trailing = Trailing.TOGGLE, toggleOn = on)

/** Choice row: server label, picked option as value, chevron. */
internal fun listModel(key: Int, label: String, picked: String) =
    ListRowModel(key = key, title = label, value = picked, trailing = Trailing.CHEVRON)

class SettingsActivity : TushflixActivity() {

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

    private class ChoiceRow(
        val view: View,
        val label: (DeviceSettings) -> String,
        val choices: (DeviceSettings) -> List<Choice>,
        val with: (Values, Int) -> Values,
    )

    private val local get() = (application as TushflixApp).localCatalog

    private var device: Device? = null
    private var deviceId = 0
    private var settings: DeviceSettings? = null
    private var busy = false
    private val toggles = mutableListOf<ToggleRow>()
    private val lists = mutableListOf<ChoiceRow>()
    private val rowComponent = ListRow()
    private var cache: CacheSection? = null

    override fun onResume() {
        super.onResume()
        cache?.sync()
    }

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

        SubscriptionSettings(this, findViewById(R.id.settings_account_rows))
        UpdateSettings(this, findViewById(R.id.settings_update_rows))
        PlayerSettings(this, findViewById(R.id.settings_player_rows))
        RemoteSettings(this, findViewById(R.id.settings_remote_rows))
        HiddenContentSettings(this, findViewById(R.id.settings_catalog_rows))
        HomeScreenSettings(this, findViewById(R.id.settings_home_rows))
        cache = CacheSection(this,findViewById(R.id.settings_cache_rows)).also { it.build() }
        startAccount(userRow, subRow)
    }

    /**
     * User and device are one-row lists: the screen reads the stored rows, REST refreshes them (5 min).
     * The user payload carries a synthetic id, the list needs one.
     */
    private fun startAccount(userRow: TextView, subRow: TextView) {
        val app = application as TushflixApp
        val users = ProjectionApplier<ListEntry, User>(
            NoNotifier,
            { local.decode(it.payload, User.serializer()) },
            ::entryKey,
        )
        val devices = ProjectionApplier<ListEntry, Device>(
            NoNotifier,
            { local.decode(it.payload, Device.serializer()) },
            ::entryKey,
        )
        lifecycleScope.launch {
            DblayerStore.ready.await()
            try {
                val userStream = local.listStream(USER_KEY, this)
                val deviceStream = local.listStream(DEVICE_KEY, this)
                launch {
                    userStream.projection.collect {
                        users.deliverProjection(it)
                        users.items.firstOrNull()?.let { user -> bindUser(userRow, subRow, user) }
                    }
                }
                launch {
                    deviceStream.projection.collect {
                        devices.deliverProjection(it)
                        devices.items.firstOrNull()?.let(::showDevice)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open streams failed", e)
            }
            launch {
                val result = Prefetch.syncUser(app, Ttl.ACCOUNT)
                result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $USER_KEY", it) }
                if (result.isFailure && users.items.isEmpty()) {
                    userRow.setText(R.string.error_server)
                    subRow.setText(R.string.error_server)
                }
            }
            launch {
                val result = Prefetch.syncDevice(app, Ttl.ACCOUNT)
                result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $DEVICE_KEY", it) }
                if (result.isFailure && devices.items.isEmpty()) {
                    Toast.makeText(this@SettingsActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun bindUser(userRow: TextView, subRow: TextView, user: User) {
        val name = user.profile?.name?.takeIf { it.isNotBlank() } ?: user.username.orEmpty()
        userRow.text = getString(R.string.settings_user, name)
        val sub = user.subscription
        val endTime = sub?.endTime ?: 0L
        subRow.text = when {
            sub?.active != true -> getString(R.string.settings_sub_none)
            endTime > 0 -> getString(
                R.string.settings_sub_active,
                SimpleDateFormat("dd.MM.yyyy", Locale.US).format(Date(endTime * 1000)),
            )
            else -> getString(R.string.settings_sub_active_plain)
        }
    }

    private fun showDevice(stored: Device) {
        val loaded = stored.settings
        if (loaded == null) {
            Log.e(TAG, "stored device has no settings")
            return
        }
        device = stored
        deviceId = stored.id ?: 0
        if (toggles.isEmpty()) buildRows()
        settings = loaded
        // While a change runs, the rows wait for the cache reset; apply() binds at its end.
        if (!busy) bind()
    }

    private fun buildRows() {
        val container = findViewById<android.view.ViewGroup>(R.id.settings_device_rows)
        container.removeAllViews()
        toggles.clear()
        lists.clear()

        fun toggle(read: (DeviceSettings) -> SettingOption?, with: (Values, Int) -> Values) {
            val view = rowComponent.create(container)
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
            val view = rowComponent.create(container)
            val row = ChoiceRow(view, label, choices, with)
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
        toggles.forEachIndexed { index, row ->
            val option = row.read(s)
            rowComponent.bind(row.view, toggleModel(index, option?.label.orEmpty(), option?.value == 1))
        }
        lists.forEachIndexed { index, row ->
            val picked = row.choices(s).firstOrNull { it.selected }?.label.orEmpty()
            rowComponent.bind(row.view, listModel(TOGGLE_COUNT + index, row.label(s), picked))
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

    private fun onList(row: ChoiceRow) {
        val s = settings ?: return
        val choices = row.choices(s)
        if (choices.isEmpty()) return
        ChoiceDialog.single(this, row.label(s), choices.map { it.label }, choices.indexOfFirst { it.selected }) { which ->
            apply(row.with(currentValues(s), choices[which].id))
        }
    }

    /** Posts all 7 values. Failure keeps the previous state on screen and shows a toast. */
    private fun apply(values: Values) {
        if (busy) return
        busy = true
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                changeStreamSettings(
                    previous = checkNotNull(settings) { "no settings on screen" },
                    values = ::currentValues,
                    post = {
                        app.apiClient.catalog.updateDeviceSettings(
                            id = deviceId,
                            supportSsl = values.ssl,
                            supportHevc = values.hevc,
                            supportHdr = values.hdr,
                            support4k = values.k4,
                            mixedPlaylist = values.mixed,
                            streamingType = values.streaming,
                            serverLocation = values.location,
                        ).settings ?: error("no settings in answer")
                    },
                    store = { answered ->
                        val stored = device ?: error("no stored device")
                        settings = answered
                        // The answer is the new device state: one write, no second REST call.
                        local.replaceList(
                            DEVICE_KEY,
                            listOf(local.encode(stored.copy(settings = answered), Device.serializer())),
                        ).getOrThrow()
                    },
                    reset = {
                        resetStreamCache(app)
                        cache?.sync()
                    },
                )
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
        HomeChannelsSync.afterSignOut(app)
        startActivity(Intent(this, ActivateActivity::class.java))
        finish()
    }
}

/** Free space, device storage of `filesDir`. */
private data class Storage(val freeBytes: Long, val policyFreeBytes: Long, val totalBytes: Long)

/**
 * Settings section "Cache" (spec 10 M3): free space, used and limit per kind, mode, manual sliders
 * (D-pad LEFT/RIGHT, 50 MB), clear actions. Each change is saved, given to MediaLayer, then shown again.
 */
private class CacheSection(private val activity: FragmentActivity, private val container: ViewGroup) {

    private val saved = CacheSettings(activity)
    private val rows = ListRow()
    private val sliders = SliderRow()

    private lateinit var freeRow: View
    private lateinit var imagesRow: View
    private lateinit var videoRow: View
    private lateinit var modeRow: View
    private lateinit var videoSlider: View
    private lateinit var imagesSlider: View

    private var storage = Storage(0L, 0L, 0L)

    fun build() {
        freeRow = addRow(null)
        imagesRow = addRow(null)
        videoRow = addRow(null)
        modeRow = addRow { toggleMode() }
        videoSlider = addSlider { step(Kind.VIDEO, it) }
        imagesSlider = addSlider { step(Kind.IMAGE, it) }
        addRow { clear(Kind.IMAGE) }.also { rows.bind(it, action(R.string.cache_clear_images)) }
        addRow { clear(Kind.VIDEO) }.also { rows.bind(it, action(R.string.cache_clear_video)) }
        addRow { clear(null) }.also { rows.bind(it, action(R.string.cache_clear_all)) }
    }

    /** Gives the core the current limits, then reads storage and usage again. */
    fun sync() {
        activity.lifecycleScope.launch {
            guarded { (activity.application as TushflixApp).cacheKeeper.apply() }
            show()
        }
    }

    private fun addRow(onClick: (() -> Unit)?): View {
        val view = rows.create(container)
        if (onClick != null) view.setOnClickListener { onClick() }
        container.addView(view)
        return view
    }

    private fun addSlider(onStep: (Int) -> Unit): View {
        val view = sliders.create(container)
        sliders.onStep(view, onStep)
        container.addView(view)
        return view
    }

    private fun action(titleRes: Int) = ListRowModel(key = titleRes, title = activity.getString(titleRes))

    private fun size(bytes: Long) =
        formatSize(bytes, activity.getString(R.string.size_mb), activity.getString(R.string.size_gb))

    private fun limits(): CacheLimits =
        effectiveLimits(saved.mode, saved.videoMb, saved.imagesMb, storage.policyFreeBytes, storage.totalBytes)

    private suspend fun readStorage(): Storage = withContext(Dispatchers.IO) {
        val stat = StatFs(activity.filesDir.absolutePath)
        Storage(
            freeBytes = stat.availableBytes,
            policyFreeBytes = policyFreeBytes(stat.availableBytes, MediaLayerSetup.ownCacheBytes(activity)),
            totalBytes = stat.totalBytes,
        )
    }

    /** Runs [block]; a core failure is logged, a cancel goes on. */
    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "cache action failed", e)
        }
    }

    private suspend fun show() {
        storage = readStorage()
        var usage = emptyMap<Kind, Long>()
        guarded { usage = MediaLayerSetup.usage() }
        val now = limits()
        val top = ceilings(storage.policyFreeBytes, storage.totalBytes)
        val manual = saved.mode == CacheMode.MANUAL

        rows.bind(
            freeRow,
            ListRowModel(key = "free", title = activity.getString(R.string.cache_free), value = size(storage.freeBytes)),
        )
        rows.bind(
            imagesRow,
            ListRowModel(
                key = "images",
                title = activity.getString(R.string.cache_images, size(usage[Kind.IMAGE] ?: 0L), size(now.imagesBytes)),
            ),
        )
        rows.bind(
            videoRow,
            ListRowModel(
                key = "video",
                title = activity.getString(R.string.cache_video, size(usage[Kind.VIDEO] ?: 0L), size(now.videoBytes)),
            ),
        )
        val modeName = activity.getString(if (manual) R.string.cache_mode_manual else R.string.cache_mode_auto)
        rows.bind(modeRow, listModel(MODE_ROW_KEY,activity.getString(R.string.cache_mode), modeName))

        videoSlider.expandVisible(manual)
        imagesSlider.expandVisible(manual)
        sliders.bind(
            videoSlider,
            SliderRowModel("video", activity.getString(R.string.cache_slider_video), size(now.videoBytes), fillFraction(now.videoBytes, top.videoBytes)),
        )
        sliders.bind(
            imagesSlider,
            SliderRowModel("images", activity.getString(R.string.cache_slider_images), size(now.imagesBytes), fillFraction(now.imagesBytes, top.imagesBytes)),
        )
    }

    private fun toggleMode() {
        if (saved.mode == CacheMode.AUTO) {
            // Manual starts from what auto gave, lowered to the ceilings when stored.
            val auto = autoLimits(storage.policyFreeBytes, storage.totalBytes)
            saved.videoMb = auto.videoBytes / MB
            saved.imagesMb = auto.imagesBytes / MB
            saved.mode = CacheMode.MANUAL
        } else {
            saved.mode = CacheMode.AUTO
        }
        sync()
    }

    private fun step(kind: Kind, direction: Int) {
        val top = ceilings(storage.policyFreeBytes, storage.totalBytes)
        val now = limits()
        if (kind == Kind.VIDEO) {
            saved.videoMb = stepMb(now.videoBytes / MB, direction, top.videoBytes)
        } else {
            saved.imagesMb = stepMb(now.imagesBytes / MB, direction, top.imagesBytes)
        }
        sync()
    }

    private fun clear(kind: Kind?) {
        activity.lifecycleScope.launch {
            guarded { MediaLayerSetup.clear(kind) }
            show()
        }
    }
}
