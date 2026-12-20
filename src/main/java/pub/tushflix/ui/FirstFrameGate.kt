package pub.tushflix.ui

/**
 * Hold state of a first frame or a snapshot (spec 07-ui-redesign W0.5a, W0.5b): holds from
 * [start] until [ready] or [timeoutMs] have passed. The clock is injected so the rule is
 * testable without a device.
 */
class FirstFrameGate(
    private val clockMs: () -> Long,
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    private var startedAt = NOT_STARTED
    private var released = false

    fun start() {
        if (startedAt == NOT_STARTED) startedAt = clockMs()
    }

    /** The content is bound: the hold ends. Valid before [start] too; then the hold never begins. */
    fun ready() {
        released = true
    }

    fun holds(): Boolean = !released && startedAt != NOT_STARTED && clockMs() - startedAt < timeoutMs

    companion object {
        const val TIMEOUT_MS = 300L
        private const val NOT_STARTED = -1L
    }
}
