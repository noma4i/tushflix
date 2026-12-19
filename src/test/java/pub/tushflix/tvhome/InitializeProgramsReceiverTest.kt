package pub.tushflix.tvhome

import org.junit.Assert.assertEquals
import org.junit.Test

class InitializeProgramsReceiverTest {

    @Test
    fun validTokenSyncsEverything() {
        assertEquals(InitializeAction.FULL_SYNC, initializeAction(hasValidToken = true))
    }

    @Test
    fun noTokenCreatesOnlyDefaultChannel() {
        assertEquals(InitializeAction.DEFAULT_CHANNEL_ONLY, initializeAction(hasValidToken = false))
    }
}
