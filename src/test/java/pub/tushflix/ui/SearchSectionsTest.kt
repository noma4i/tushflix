package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.model.Item

class SearchSectionsTest {

    private fun films(vararg ids: Int) = ids.map { Item(id = it, title = "film $it") }

    private fun running(vararg ids: Int) = SearchSection(films(*ids))

    private fun done(vararg ids: Int) = SearchSection(films(*ids), synced = true)

    private val failed = SearchSection(synced = true, failed = true)

    private data class Shown(val name: String, val sections: List<SearchSection>, val rows: List<String>)

    @Test
    fun sectionsShowInOrderOnceEverySectionBeforeIsAnswered() {
        listOf(
            Shown("director before titles", listOf(running(), done(2), done()), emptyList()),
            Shown(
                "titles arrive, both show",
                listOf(done(1), done(2), done()),
                listOf("TITLE:1", "DIRECTOR", "DIRECTOR:2"),
            ),
            Shown("stored titles answer while syncing", listOf(running(1), running(), done(3)), listOf("TITLE:1")),
            Shown("empty titles, director rows", listOf(done(), done(2), running()), listOf("DIRECTOR", "DIRECTOR:2")),
            Shown(
                "a film stands once",
                listOf(done(1), done(), done(1, 3)),
                listOf("TITLE:1", "CAST", "CAST:3"),
            ),
            Shown("only repeats, no header", listOf(done(1), done(1), done()), listOf("TITLE:1")),
            Shown("all empty", listOf(done(), done(), done()), emptyList()),
        ).forEach { case ->
            assertEquals(case.name, case.rows, searchRows(case.sections).map { it.key })
        }
    }

    private data class Message(val name: String, val sections: List<SearchSection>, val message: SearchMessage)

    @Test
    fun theMessageComesOnlyAfterEverySyncEndedWithNoFilm() {
        listOf(
            Message("all empty", listOf(done(), done(), done()), SearchMessage.EMPTY),
            Message("all empty, one failed", listOf(done(), failed, done()), SearchMessage.SERVER_ERROR),
            Message("one failed beside rows", listOf(failed, done(2), done()), SearchMessage.NONE),
            Message("still running", listOf(done(), failed, running()), SearchMessage.NONE),
            Message(
                "found films all hidden, one failed",
                listOf(done().copy(allHidden = true), failed, done()),
                SearchMessage.ALL_HIDDEN,
            ),
        ).forEach { case ->
            assertEquals(case.name, case.message, searchMessage(case.sections))
        }
    }
}
