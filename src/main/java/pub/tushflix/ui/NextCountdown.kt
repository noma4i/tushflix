package pub.tushflix.ui

import android.view.KeyEvent

internal const val COUNTDOWN_MS = 15_000L
private const val SECOND_MS = 1_000L

/** Keys of the system: they pass through the countdown. */
private val SYSTEM_KEYS = setOf(
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_MUTE,
    KeyEvent.KEYCODE_POWER,
    KeyEvent.KEYCODE_TV_POWER,
    KeyEvent.KEYCODE_STB_POWER,
    KeyEvent.KEYCODE_AVR_POWER,
    KeyEvent.KEYCODE_SLEEP,
    KeyEvent.KEYCODE_SOFT_SLEEP,
    KeyEvent.KEYCODE_WAKEUP,
)

private val START_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)

internal sealed interface CountdownState {
    data object Hidden : CountdownState
    data class Counting(val next: PickedMedia, val endMs: Long) : CountdownState
    data class Stopped(val next: PickedMedia) : CountdownState
}

/** What the first down of a key did. */
internal enum class CountdownKey { PASS, EAT, STOPPED, START }

/**
 * W4.7.13: the countdown to the next episode. [tick] and [start] hand the episode out and hide the countdown,
 * so one countdown starts at most one episode.
 */
internal class NextCountdown(private val clock: () -> Long) {
    var state: CountdownState = CountdownState.Hidden
        private set

    val active: Boolean get() = state != CountdownState.Hidden

    /** The media ended and [next] follows it. */
    fun ended(next: PickedMedia) {
        state = CountdownState.Counting(next, clock() + COUNTDOWN_MS)
    }

    /** True when the countdown owns [code]. BACK on the stopped screen leaves the player, so it is not owned. */
    fun consumes(code: Int): Boolean = active && code !in SYSTEM_KEYS &&
        !(state is CountdownState.Stopped && code == KeyEvent.KEYCODE_BACK)

    /** The first down of a key. On [CountdownKey.START] the caller takes the episode with [start]. */
    fun press(code: Int): CountdownKey {
        if (!consumes(code)) return CountdownKey.PASS
        return when {
            state is CountdownState.Counting -> {
                stop()
                CountdownKey.STOPPED
            }
            code in START_KEYS -> CountdownKey.START
            else -> CountdownKey.EAT
        }
    }

    /** A key or a stopped screen: a counting countdown stops for good. */
    fun stop() {
        val counting = state as? CountdownState.Counting ?: return
        state = CountdownState.Stopped(counting.next)
    }

    /** The episode to start when the time is over, else null. */
    fun tick(): PickedMedia? {
        val counting = state as? CountdownState.Counting ?: return null
        return if (clock() >= counting.endMs) start() else null
    }

    /** The button or the end of the time: the episode, once. */
    fun start(): PickedMedia? {
        val next = when (val current = state) {
            CountdownState.Hidden -> return null
            is CountdownState.Counting -> current.next
            is CountdownState.Stopped -> current.next
        }
        state = CountdownState.Hidden
        return next
    }

    /** Another source replaces the countdown. */
    fun reset() {
        state = CountdownState.Hidden
    }

    /** Time left of a counting countdown, else 0. */
    fun remainingMs(): Long {
        val counting = state as? CountdownState.Counting ?: return 0
        return (counting.endMs - clock()).coerceAtLeast(0)
    }

    /** The number in the ring: 15 at the start, 1 during the last second. */
    fun secondsLeft(): Int = ((remainingMs() + SECOND_MS - 1) / SECOND_MS).toInt()

    /** Delay until [secondsLeft] changes. */
    fun msToNextSecond(): Long = (remainingMs() - 1).coerceAtLeast(0) % SECOND_MS + 1
}
