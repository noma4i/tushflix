package pub.tushflix.ui

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.remote.RemotePhoneInfo

class RemotePhonesTest {

    private val zone = TimeZone.getTimeZone("Europe/Berlin")
    private val words = RemoteTimeWords("today %1\$s", "yesterday %1\$s", (1..12).map { "m$it" })

    private fun time(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, hour, minute)
        }.timeInMillis

    private fun phone(id: String, name: String, lastUsed: Long) = RemotePhoneInfo(id, name, lastUsed, false)

    @Test
    fun `equal names are numbered in pairing order and the last used row is first`() {
        val rows = remotePhoneRows(
            listOf(phone("a", "Phone", 1), phone("b", "Phone 2", 4), phone("c", "Phone", 3), phone("d", "", 2)),
            unnamed = "Phone",
        )

        assertEquals(listOf("b", "c", "d", "a"), rows.map { it.phone.id })
        assertEquals(listOf("Phone 2", "Phone 3", "Phone 4", "Phone"), rows.map { it.title })
    }

    @Test
    fun `the time text changes at midnight of the given zone`() {
        val now = time(2026, 3, 30, 0, 0)
        fun text(lastUsed: Long) = remoteTimeText(lastUsed, now, zone, words)

        assertEquals("today 00:00", text(now))
        assertEquals("yesterday 23:59", text(time(2026, 3, 29, 23, 59)))
        // The day of the clock change is 23 hours long.
        assertEquals("yesterday 00:00", text(time(2026, 3, 29, 0, 0)))
        assertEquals("28 m3", text(time(2026, 3, 28, 23, 59)))
        assertEquals(
            "yesterday 21:05",
            remoteTimeText(time(2025, 12, 31, 21, 5), time(2026, 1, 1, 9, 0), zone, words),
        )
    }

    @Test
    fun `the focus stays on its phone or goes to the next row, else to the previous one`() {
        val before = listOf("a", "b", "c")

        assertEquals("b", remoteFocus("b", before, listOf("b", "a", "c")))
        assertEquals("c", remoteFocus("b", before, listOf("a", "c")))
        assertEquals("b", remoteFocus("a", before, listOf("b", "c")))
        assertEquals("b", remoteFocus("c", before, listOf("a", "b")))
        assertNull(remoteFocus("a", listOf("a"), emptyList()))
    }

    @Test
    fun `connected phones come first under their header and rows move as phones connect and leave`() {
        fun screen(vararg connected: String): List<String> {
            val phones = listOf("a" to 1L, "b" to 3L, "c" to 2L)
                .map { (id, used) -> RemotePhoneInfo(id, id, used, id in connected) }
            return phoneItems(remotePhoneRows(phones, "Phone")) { it.id }.map { it.key }
        }

        assertEquals(listOf("forget", "group:false", "phone:b", "phone:c", "phone:a"), screen())
        assertEquals(
            listOf("forget", "group:true", "phone:c", "phone:a", "group:false", "phone:b"),
            screen("a", "c"),
        )
        assertEquals(listOf("forget", "group:true", "phone:b", "phone:c", "phone:a"), screen("a", "b", "c"))
        assertEquals(emptyList<PhoneListItem>(), phoneItems(emptyList()) { it.id })
    }
}
