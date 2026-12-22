package pub.tushflix.update

/** U4b: the 4 steps of the window as data; the window turns [StepFact] into words. */

enum class StepStatus { WAITING, NOW, DONE, FAILED }

/** What one step knows; a step that waits has none. */
sealed interface StepFact {
    data class Connecting(val host: String) : StepFact
    data class Receiving(
        val host: String,
        val file: String,
        val bytes: Long,
        val size: Long,
        val bytesPerSecond: Long,
        val secondsLeft: Long?,
    ) : StepFact

    data class Received(val size: Long) : StepFact
    data object ShaMatches : StepFact
    data object ChecksPassed : StepFact
    data object InstallerOpened : StepFact
    data object ConfirmQuestion : StepFact
    data class NoSpace(val neededBytes: Long) : StepFact
    data object NoNetwork : StepFact
    data class Http(val code: Long) : StepFact
    data object ChecksumMismatch : StepFact
    data object IdentityMismatch : StepFact
    data class InstallFailed(val code: Long) : StepFact
}

data class StepLine(val step: UpdateStep, val status: StepStatus, val fact: StepFact?)

/** The 4 lines of [state]; empty while the window only offers the update. */
fun stepLines(state: UpdateState): List<StepLine> {
    val (current, status) = when (state) {
        is UpdateState.Hidden, is UpdateState.Offer -> return emptyList()
        is UpdateState.Downloading -> UpdateStep.DOWNLOAD to StepStatus.NOW
        is UpdateState.Checking -> UpdateStep.CHECK to StepStatus.NOW
        is UpdateState.Permission -> UpdateStep.HAND_OVER to StepStatus.WAITING
        is UpdateState.HandingOver -> UpdateStep.HAND_OVER to StepStatus.NOW
        is UpdateState.Confirming -> UpdateStep.CONFIRM to StepStatus.NOW
        is UpdateState.Failed -> state.step to StepStatus.FAILED
    }
    val info = (state as UpdateState.Shown).info
    return UpdateStep.entries.map { step ->
        when {
            step.ordinal < current.ordinal -> StepLine(step, StepStatus.DONE, doneFact(step, info))
            step == current -> StepLine(step, status, currentFact(state))
            else -> StepLine(step, StepStatus.WAITING, null)
        }
    }
}

private fun doneFact(step: UpdateStep, info: UpdateInfo): StepFact? = when (step) {
    UpdateStep.DOWNLOAD -> StepFact.Received(info.size)
    UpdateStep.CHECK -> StepFact.ChecksPassed
    UpdateStep.HAND_OVER -> StepFact.InstallerOpened
    UpdateStep.CONFIRM -> null
}

private fun currentFact(state: UpdateState.Shown): StepFact? {
    val info = state.info
    return when (state) {
        is UpdateState.Downloading -> if (state.bytes <= 0L) {
            StepFact.Connecting(hostOf(info.url))
        } else {
            StepFact.Receiving(
                hostOf(info.url),
                fileOf(info.url),
                state.bytes,
                info.size,
                state.bytesPerSecond,
                secondsLeft(info.size - state.bytes, state.bytesPerSecond),
            )
        }
        is UpdateState.Checking -> StepFact.ShaMatches
        is UpdateState.HandingOver -> null
        is UpdateState.Confirming -> StepFact.ConfirmQuestion
        is UpdateState.Failed -> when (state.failure) {
            Failure.NO_SPACE -> StepFact.NoSpace(state.detail)
            Failure.NETWORK -> StepFact.NoNetwork
            Failure.HTTP -> StepFact.Http(state.detail)
            Failure.CORRUPT -> StepFact.ChecksumMismatch
            Failure.IDENTITY -> StepFact.IdentityMismatch
            Failure.INSTALL -> StepFact.InstallFailed(state.detail)
        }
        is UpdateState.Offer, is UpdateState.Permission -> null
    }
}

/** Lines whose status is new in [new]: the start and the end of a step, for the log. */
fun stepChanges(old: UpdateState, new: UpdateState): List<StepLine> {
    val before = stepLines(old).associate { it.step to it.status }
    return stepLines(new).filter { it.status != StepStatus.WAITING && before[it.step] != it.status }
}
