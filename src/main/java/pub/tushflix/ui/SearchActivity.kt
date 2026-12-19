package pub.tushflix.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PorterDuff
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.Item

private const val EXTRA_VOICE = "voice_mode"
private const val SEARCH_DEBOUNCE_MS = 400L
private const val SILENCE_END_MS = 2000L
private const val GRID_COLUMNS = 6
private const val PULSE_MS = 500L
private const val PULSE_SCALE = 1.3f

/**
 * Opens the search screen with voice mode on when [event] is KEYCODE_SEARCH or KEYCODE_VOICE_ASSIST.
 * Every screen calls it from its key dispatch: there is no shared base activity.
 */
fun Activity.handleSearchKey(event: KeyEvent): Boolean {
    if (event.action != KeyEvent.ACTION_DOWN) return false
    if (event.keyCode != KeyEvent.KEYCODE_SEARCH && event.keyCode != KeyEvent.KEYCODE_VOICE_ASSIST) return false
    startActivity(Intent(this, SearchActivity::class.java).putExtra(EXTRA_VOICE, true))
    return true
}

/**
 * Search screen: live query by title (400 ms after typing stops), voice input, results as item cards,
 * card -> InfoActivity.
 */
class SearchActivity : FragmentActivity() {

    private lateinit var input: EditText
    private lateinit var mic: ImageView
    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    private var searchJob: Job? = null
    private var recognizer: SpeechRecognizer? = null
    private var pulse: ObjectAnimator? = null
    private var listening = false
    private var settingText = false
    private var focusFirstResult = false

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening() else mic.visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        input = findViewById(R.id.search_input)
        mic = findViewById(R.id.search_mic)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, GRID_COLUMNS)
        attachTouchFocusSync(list)
        input.doAfterTextChanged { if (!settingText) scheduleSearch(it?.toString().orEmpty()) }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                scheduleSearch(input.text.toString(), immediate = true)
                hideKeyboard()
                focusFirstResult = true
                true
            } else {
                false
            }
        }
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            if (newFocus != null && newFocus !== input && list.findContainingViewHolder(newFocus) != null) hideKeyboard()
        }
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            mic.setOnClickListener { if (listening) stopListening() else startVoice() }
        } else {
            mic.visibility = View.GONE
        }
        handleVoiceIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleVoiceIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && listening) {
            stopListening()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && keyboardShown()) {
            hideKeyboard()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_SEARCH || keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) {
            if (mic.visibility == View.VISIBLE && !listening) startVoice()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        stopListening()
        super.onStop()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    private fun handleVoiceIntent(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_VOICE, false) && mic.visibility == View.VISIBLE) {
            intent.removeExtra(EXTRA_VOICE)
            startVoice()
        }
    }

    private fun keyboardShown(): Boolean =
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun hideKeyboard() {
        getSystemService(Context.INPUT_METHOD_SERVICE).let { it as InputMethodManager }
            .hideSoftInputFromWindow(input.windowToken, 0)
    }

    /** One debounce job: every call cancels the pending one and starts again. */
    private fun scheduleSearch(raw: String, immediate: Boolean = false) {
        searchJob?.cancel()
        val query = raw.trim()
        if (query.isEmpty()) {
            emptyView.visibility = View.GONE
            list.adapter = null
            return
        }
        searchJob = lifecycleScope.launch {
            if (!immediate) delay(SEARCH_DEBOUNCE_MS)
            runSearch(query)
        }
    }

    private suspend fun runSearch(query: String) {
        val app = application as TushflixApp
        try {
            val response = app.apiClient.catalog.searchItems(query, "title", 20)
            show(response.items ?: emptyList(), 0)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            show(emptyList(), R.string.error_server)
        }
    }

    private fun show(found: List<Item>, errorRes: Int) {
        list.adapter = ItemCardsAdapter(found) { id ->
            if (id > 0) {
                startActivity(Intent(this, InfoActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }
        if (focusFirstResult) {
            focusFirstResult = false
            list.post { list.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
        }
        when {
            errorRes != 0 -> {
                emptyView.setText(errorRes)
                emptyView.visibility = View.VISIBLE
            }
            found.isEmpty() -> {
                emptyView.setText(R.string.search_empty)
                emptyView.visibility = View.VISIBLE
            }
            else -> emptyView.visibility = View.GONE
        }
    }

    private fun startVoice() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) startListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startListening() {
        if (listening) return
        val engine = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        listening = true
        hideKeyboard()
        startPulse()
        engine.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_END_MS)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_END_MS)
            },
        )
    }

    private fun stopListening() {
        if (!listening) return
        recognizer?.cancel()
        endListening()
    }

    private fun endListening() {
        listening = false
        pulse?.cancel()
        pulse = null
        mic.scaleX = 1f
        mic.scaleY = 1f
        mic.clearColorFilter()
    }

    private fun startPulse() {
        mic.setColorFilter(ContextCompat.getColor(this, R.color.tushflix_accent), PorterDuff.Mode.SRC_IN)
        pulse = ObjectAnimator.ofPropertyValuesHolder(
            mic,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, PULSE_SCALE),
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, PULSE_SCALE),
        ).apply {
            duration = PULSE_MS
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }

    private fun setQueryText(text: String) {
        settingText = true
        input.setText(text)
        input.setSelection(text.length)
        settingText = false
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) {
            val text = firstResult(partialResults) ?: return
            setQueryText(text)
        }

        override fun onResults(results: Bundle?) {
            endListening()
            val text = firstResult(results) ?: return
            setQueryText(text)
            scheduleSearch(text, immediate = true)
        }

        override fun onError(error: Int) {
            endListening()
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun firstResult(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
}
