package pub.tushflix.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BulletSpan
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.media.formatSize
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.applyEdgeFade
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.update.Failure
import pub.tushflix.update.NoteGroup
import pub.tushflix.update.NoteSection
import pub.tushflix.update.UpdateEvent
import pub.tushflix.update.UpdateInfo
import pub.tushflix.update.UpdateState
import pub.tushflix.update.WindowButton
import pub.tushflix.update.focusAfter
import pub.tushflix.update.hasPrimary
import pub.tushflix.update.notesScroll

/** Lines of the notes one press of UP or DOWN moves (U3a). */
private const val SCROLL_LINES = 3

/**
 * The window of a newer version over Home (spec 13 U3). It waits while [covered] (the phone remote
 * overlay) is true, and keeps every focus and D-pad key while it is open.
 */
internal class UpdateWindow(
    private val activity: RootActivity,
    covered: StateFlow<Boolean>,
    /** Views under the window that must not take the focus; the rail is the last. */
    private val behind: List<ViewGroup>,
    /** Puts the focus back on Home after the window closes; the argument says the rail had it. */
    private val restoreFocus: (Boolean) -> Unit,
) {
    private val updates = (activity.application as TushflixApp).updates
    private val window: View = activity.findViewById(R.id.update_window)
    private val title: TextView = activity.findViewById(R.id.update_title)
    private val message: TextView = activity.findViewById(R.id.update_message)
    private val scroll: ScrollView = activity.findViewById(R.id.update_scroll)
    private val notes: TextView = activity.findViewById(R.id.update_notes)
    private val size: TextView = activity.findViewById(R.id.update_size)
    private val steps: View = activity.findViewById(R.id.update_steps)
    private val stepsBinder = UpdateStepsBinder(activity, steps)
    private val progress: ProgressBar = activity.findViewById(R.id.update_progress)
    private val primary: Button = activity.findViewById(R.id.update_primary)
    private val cancel: Button = activity.findViewById(R.id.update_cancel)

    /** What the window shows now; [UpdateState.Hidden] while it is closed. */
    private var shown: UpdateState = UpdateState.Hidden
    private val open get() = shown is UpdateState.Shown
    private var railHadFocus = false
    private var focusable = emptyList<Int>()
    private var notesOf: UpdateInfo? = null

    /** Registered before the activity starts, as the Result API asks. */
    private val installer = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updates.onInstallerResult(it.resultCode, it.data)
    }

    init {
        // In code: the ScrollView constructor makes itself focusable over the XML.
        scroll.isFocusable = false
        scroll.applyEdgeFade(FadeAxis.Vertical)
        primary.setOnClickListener {
            if (updates.state.value is UpdateState.Permission) openPermissionSettings() else updates.start()
        }
        cancel.setOnClickListener { updates.send(UpdateEvent.Cancel) }
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    // U6a: the full system installer screen, started by this visible Home.
                    updates.installRequest.filterNotNull().collect { intent ->
                        installer.launch(intent)
                        updates.installerStarted(activity.taskId)
                    }
                }
                combine(updates.state, covered, ::Pair).collect { (state, hidden) ->
                    if (state is UpdateState.Shown && !hidden) show(state) else close()
                }
            }
        }
    }

    /** True when the key belongs to the window. */
    fun handleKey(event: KeyEvent): Boolean {
        if (!open) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        when (backKeyCode(event.keyCode)) {
            // On release, so the release of the same press does not reach Home.
            KeyEvent.KEYCODE_BACK -> if (!down) updates.send(UpdateEvent.Cancel)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (down && primary.isVisible) primary.requestFocus()
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) cancel.requestFocus()
            // A held key repeats the press, so the scroll goes on; eaten at the ends too.
            KeyEvent.KEYCODE_DPAD_UP -> if (down) scrollNotes(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (down) scrollNotes(1)
            KeyEvent.KEYCODE_SEARCH -> Unit
            else -> return false
        }
        return true
    }

    private fun scrollNotes(direction: Int) {
        val viewport = scroll.height - scroll.paddingTop - scroll.paddingBottom
        val step = SCROLL_LINES * notes.lineHeight
        scroll.smoothScrollTo(0, notesScroll(scroll.scrollY, direction, step, notes.height, viewport))
    }

    private fun show(state: UpdateState.Shown) {
        if (!open) {
            scroll.scrollTo(0, 0)
            railHadFocus = behind.last().hasFocus()
            focusable = behind.map { it.descendantFocusability }
            behind.forEach { it.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS }
        }
        // Read before bind: hiding a button moves its focus.
        val focused = when {
            primary.hasFocus() -> WindowButton.PRIMARY
            cancel.hasFocus() -> WindowButton.CANCEL
            else -> null
        }
        val target = focusAfter(shown, state, focused)
        shown = state
        bind(state)
        window.fadeVisible(true)
        // Posted: a button that was just shown has no size yet and cannot take the focus.
        if (target != focused) {
            window.post { if (open) (if (target == WindowButton.PRIMARY) primary else cancel).requestFocus() }
        }
    }

    private fun close() {
        if (!open) return
        shown = UpdateState.Hidden
        behind.forEachIndexed { index, view -> view.descendantFocusability = focusable[index] }
        window.fadeVisible(false)
        restoreFocus(railHadFocus)
    }

    private fun bind(state: UpdateState.Shown) {
        val info = state.info
        title.text = activity.getString(R.string.update_title, info.version)
        // Built once per release: progress rebinds the window many times and must not move the scroll.
        if (info != notesOf) {
            notesOf = info
            notes.text = notesText(info.notes)
        }
        scroll.isVisible = info.notes.isNotEmpty()

        val status = when (state) {
            is UpdateState.Offer -> if (state.refused) R.string.update_refused else null
            is UpdateState.Permission -> R.string.update_permission
            is UpdateState.Failed -> failureText(state.failure)
            is UpdateState.Downloading, is UpdateState.Checking,
            is UpdateState.HandingOver, is UpdateState.Confirming,
            -> null
        }
        status?.let(message::setText)
        message.isVisible = status != null
        steps.isVisible = stepsBinder.bind(state)

        progress.isVisible = state is UpdateState.Downloading
        size.isVisible = state is UpdateState.Offer || state is UpdateState.Downloading
        if (state is UpdateState.Downloading) {
            val percent = (state.bytes * 100 / info.size).toInt()
            progress.progress = percent
            size.text = activity.getString(R.string.update_progress, percent, mb(state.bytes), mb(info.size))
        } else {
            size.text = mb(info.size)
        }

        val action = when (state) {
            is UpdateState.Offer -> R.string.update_install
            is UpdateState.Permission -> R.string.update_open_settings
            is UpdateState.Failed -> R.string.update_retry
            is UpdateState.Downloading, is UpdateState.Checking,
            is UpdateState.HandingOver, is UpdateState.Confirming,
            -> null
        }
        action?.let(primary::setText)
        primary.isVisible = hasPrimary(state)
    }

    /** The headings in bold, every note a paragraph with a hanging bullet. */
    private fun notesText(groups: List<NoteGroup>): CharSequence {
        val text = SpannableStringBuilder()
        val gap = activity.resources.getDimensionPixelSize(R.dimen.space_sm)
        fun line(value: String, span: Any) {
            val start = text.length
            text.append(value).append('\n')
            text.setSpan(span, start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        groups.forEach { group ->
            group.section?.let { section ->
                if (text.isNotEmpty()) text.append('\n')
                line(activity.getString(sectionTitle(section)), StyleSpan(Typeface.BOLD))
            }
            group.notes.forEach { line(it, BulletSpan(gap)) }
        }
        return text.trimEnd()
    }

    private fun sectionTitle(section: NoteSection) = when (section) {
        NoteSection.ADDED -> R.string.update_group_added
        NoteSection.CHANGED -> R.string.update_group_changed
        NoteSection.FIXED -> R.string.update_group_fixed
        NoteSection.REMOVED -> R.string.update_group_removed
    }

    private fun failureText(failure: Failure) = when (failure) {
        Failure.NO_SPACE -> R.string.update_no_space
        Failure.NETWORK, Failure.HTTP -> R.string.update_download_failed
        Failure.CORRUPT, Failure.IDENTITY -> R.string.update_corrupt
        Failure.INSTALL -> R.string.update_install_failed
    }

    private fun mb(bytes: Long) =
        formatSize(bytes, activity.getString(R.string.size_mb), activity.getString(R.string.size_gb))

    private fun openPermissionSettings() {
        val own = Uri.parse("package:${activity.packageName}")
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) throw ActivityNotFoundException()
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, own))
        } catch (_: ActivityNotFoundException) {
            activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        }
    }
}
