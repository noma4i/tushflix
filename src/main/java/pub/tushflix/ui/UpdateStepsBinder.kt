package pub.tushflix.ui

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.TextView
import pub.tushflix.R
import pub.tushflix.media.formatSize
import pub.tushflix.update.StepFact
import pub.tushflix.update.StepStatus
import pub.tushflix.update.UpdateState
import pub.tushflix.update.UpdateStep
import pub.tushflix.update.formatMbTenths
import pub.tushflix.update.stepLines

private const val SECONDS_PER_MINUTE = 60L

/**
 * U4b: fills the 4 step views of `update_steps.xml` (one per step: a mark and a title, under it the
 * line of facts). The window over Home and the install screen share it.
 */
internal class UpdateStepsBinder(private val context: Context, root: View) {

    private val views: List<TextView> = listOf(
        R.id.update_step_1,
        R.id.update_step_2,
        R.id.update_step_3,
        R.id.update_step_4,
    ).map { root.findViewById(it) }

    /** True when [state] has steps to show. */
    fun bind(state: UpdateState.Shown): Boolean {
        val lines = stepLines(state)
        lines.forEach { line ->
            val color = when (line.status) {
                StepStatus.WAITING -> R.color.tushflix_text_muted
                StepStatus.NOW -> R.color.tushflix_focused
                StepStatus.DONE -> R.color.tushflix_text
                StepStatus.FAILED -> R.color.tushflix_accent
            }
            val mark = when (line.status) {
                StepStatus.WAITING -> R.string.update_mark_waiting
                StepStatus.NOW -> R.string.update_mark_now
                StepStatus.DONE -> R.string.update_mark_done
                StepStatus.FAILED -> R.string.update_mark_failed
            }
            val text = SpannableStringBuilder("${context.getString(mark)} ${context.getString(title(line.step))}")
            text.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            line.fact?.let { fact ->
                text.append('\n')
                val start = text.length
                text.append(factText(fact))
                text.setSpan(
                    ForegroundColorSpan(context.getColor(R.color.tushflix_text_muted)),
                    start,
                    text.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            views[line.step.ordinal].apply {
                this.text = text
                setTextColor(context.getColor(color))
            }
        }
        return lines.isNotEmpty()
    }

    private fun title(step: UpdateStep) = when (step) {
        UpdateStep.DOWNLOAD -> R.string.update_step_download
        UpdateStep.CHECK -> R.string.update_step_check
        UpdateStep.HAND_OVER -> R.string.update_step_handover
        UpdateStep.CONFIRM -> R.string.update_step_confirm
    }

    private fun factText(fact: StepFact): String = when (fact) {
        is StepFact.Connecting -> context.getString(R.string.update_fact_connecting, fact.host)
        is StepFact.Receiving -> listOfNotNull(
            context.getString(R.string.update_fact_source, fact.host, fact.file),
            context.getString(R.string.update_fact_of, mb(fact.bytes), mb(fact.size)),
            fact.bytesPerSecond.takeIf { it > 0L }
                ?.let { context.getString(R.string.update_fact_speed, formatMbTenths(it)) },
            fact.secondsLeft?.let(::timeLeft),
        ).joinToString(" \u00b7 ")
        is StepFact.Received -> context.getString(R.string.update_fact_received, mb(fact.size))
        StepFact.ShaMatches -> context.getString(R.string.update_fact_sha_ok)
        StepFact.ChecksPassed -> context.getString(R.string.update_fact_checks_ok)
        StepFact.InstallerOpened -> context.getString(R.string.update_fact_installer_opened)
        StepFact.ConfirmQuestion -> context.getString(R.string.update_fact_confirm)
        is StepFact.NoSpace -> context.getString(R.string.update_fail_space, mb(fact.neededBytes))
        StepFact.NoNetwork -> context.getString(R.string.update_fail_network)
        is StepFact.Http -> context.getString(R.string.update_fail_http, fact.code)
        StepFact.ChecksumMismatch -> context.getString(R.string.update_fail_checksum)
        StepFact.IdentityMismatch -> context.getString(R.string.update_fail_identity)
        is StepFact.InstallFailed ->
            if (fact.code == 0L) {
                context.getString(R.string.update_fail_install)
            } else {
                context.getString(R.string.update_fail_install_code, fact.code)
            }
    }

    private fun timeLeft(seconds: Long) =
        if (seconds < SECONDS_PER_MINUTE) {
            context.getString(R.string.update_fact_left_s, seconds)
        } else {
            context.getString(R.string.update_fact_left_min, (seconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE)
        }

    private fun mb(bytes: Long) =
        formatSize(bytes, context.getString(R.string.size_mb), context.getString(R.string.size_gb))
}
