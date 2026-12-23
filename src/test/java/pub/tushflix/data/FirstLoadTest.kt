package pub.tushflix.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FirstLoadTest {

    private class Load(
        val name: String,
        val synced: Boolean,
        val syncEnded: Boolean = true,
        val read: Boolean = true,
        val broken: Boolean = false,
        val stored: Boolean = false,
        val arrived: Int = 0,
    )

    @Test
    fun syncedOnlyWhenTheStoredRowsArrived() {
        listOf(
            Load("sync not ended", false, syncEnded = false, stored = true, arrived = 3),
            // A failed sync ends like a good one: the screen then tells the server error.
            Load("ended, nothing stored", true),
            Load("ended, stream not read", false, read = false),
            Load("ended, stored rows not arrived", false, stored = true),
            Load("stored rows arrived", true, stored = true, arrived = 3),
            Load("broken stream", true, broken = true, stored = true),
        ).forEach {
            val synced = firstLoadSynced(it.syncEnded, it.read, it.broken, it.stored, it.arrived)
            assertEquals(it.name, it.synced, synced)
        }
    }
}
