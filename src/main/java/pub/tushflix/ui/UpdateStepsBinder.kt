package pub.tushflix.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.widget.ImageView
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

/** The 3 views of one step row. */
private class StepRow(val icon: ImageView, val title: TextView, val fact: TextView)

/**
 * U4b, U4c: fills the 4 rows of `update_steps.xml`: a vector icon, a title, a line of facts and, in
 * the download row, a muted source line. The window over Home and the install screen share it.
 */
internal class UpdateStepsBinder(private val context: Context, root: View) {

    private val rows: List<StepRow> = listOf(
        Triple(R.id.update_step_1_icon, R.id.update_step_1_title, R.id.update_step_1_fact),
        Triple(R.id.update_step_2_icon, R.id.update_step_2_title, R.id.update_step_2_fact),
        Triple(R.id.update_step_3_icon, R.id.update_step_3_title, R.id.update_step_3_fact),
        Triple(R.id.update_step_4_icon, R.id.update_step_4_title, R.id.update_step_4_fact),
    ).map { (icon, title, fact) ->
        StepRow(root.findViewById(icon), root.findViewById(title), root.findViewById(fact))
    }
    private val source: TextView = root.findViewById(R.id.update_step_1_source)

    /** True when [state] has steps to show. */
    fun bind(state: UpdateState.Shown): Boolean {
        val lines = stepLines(state)
        source.visibility = View.GONE
        lines.forEach { line ->
            val row = rows[line.step.ordinal]
            val current = line.status == StepStatus.NOW || line.status == StepStatus.FAILED
            val titleColor = when (line.status) {
                StepStatus.WAITING, StepStatus.DONE -> R.color.tushflix_text_muted
                StepStatus.NOW -> R.color.tushflix_focused
                StepStatus.FAILED -> R.color.tushflix_accent
            }
            val icon = when (line.status) {
                StepStatus.WAITING -> R.drawable.ic_step_waiting
                StepStatus.NOW -> R.drawable.ic_step_now
                StepStatus.DONE -> R.drawable.ic_check
                StepStatus.FAILED -> R.drawable.ic_step_failed
            }
            val iconColor = when (line.status) {
                StepStatus.WAITING, StepStatus.DONE -> R.color.tushflix_text_muted
                StepStatus.NOW, StepStatus.FAILED -> R.color.tushflix_accent
            }
            row.icon.setImageResource(icon)
            row.icon.imageTintList = ColorStateList.valueOf(context.getColor(iconColor))
            row.title.setText(title(line.step))
            row.title.setTextColor(context.getColor(titleColor))
            row.title.setTypeface(Typeface.DEFAULT, if (current) Typeface.BOLD else Typeface.NORMAL)
            val fact = line.fact
            row.fact.text = fact?.let(::factText)
            row.fact.visibility = if (fact == null) View.GONE else View.VISIBLE
            row.fact.setTextColor(context.getColor(if (current) R.color.tushflix_text else R.color.tushflix_text_muted))
            if (fact is StepFact.Receiving) {
                source.text = context.getString(R.string.update_fact_source, fact.host, fact.file)
                source.visibility = View.VISIBLE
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
