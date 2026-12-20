package pub.tushflix.auth

import pub.tushflix.api.SessionHandler

/**
 * Connects 401 answers of the main API client to [AuthRepository.ensureSession].
 * [onActivationRequired] runs at most once per login (see [AuthRepository.loginEpoch]) and
 * belongs to the app: it decides whether UI may open.
 */
class SessionGuard(
    private val auth: AuthRepository,
    private val onActivationRequired: () -> Unit,
) : SessionHandler {

    private var firedEpoch = -1

    override suspend fun refreshAfterUnauthorized(rejectedToken: String?): String? =
        when (auth.ensureSession(rejectedToken)) {
            SessionState.Valid -> auth.getAccessToken()
            SessionState.NeedsActivation -> {
                requireActivation()
                null
            }
            SessionState.Offline -> null
        }

    override fun onRepeatRejected() {
        auth.clearTokens()
        requireActivation()
    }

    private fun requireActivation() {
        synchronized(this) {
            val epoch = auth.loginEpoch
            if (firedEpoch == epoch) return
            firedEpoch = epoch
        }
        onActivationRequired()
    }
}
