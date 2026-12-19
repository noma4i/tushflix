package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PosterCardTest {

    private fun model(
        posterUrl: String? = "https://img/p.jpg",
        meta: String? = null,
        progress: Int? = null,
        badge: String? = null,
        watched: Boolean = false,
    ) = PosterCardModel("k", posterUrl, "Title", meta, progress, badge, watched)

    @Test
    fun viewStateByModel() {
        val cases = listOf(
            "plain" to (model() to PosterCardViewState("Title", "", false, false, 0, false, "", false, false)),
            "meta" to (model(meta = "1983") to PosterCardViewState("Title", "1983", true, false, 0, false, "", false, false)),
            "blank meta" to (model(meta = " ") to PosterCardViewState("Title", " ", false, false, 0, false, "", false, false)),
            "progress" to (model(progress = 42) to PosterCardViewState("Title", "", false, false, 42, true, "", false, false)),
            "progress zero" to (model(progress = 0) to PosterCardViewState("Title", "", false, false, 0, false, "", false, false)),
            "progress clamped" to (model(progress = 140) to PosterCardViewState("Title", "", false, false, 100, true, "", false, false)),
            "badge" to (model(badge = "+3") to PosterCardViewState("Title", "", false, false, 0, false, "+3", true, false)),
            "watched replaces badge and progress" to
                (model(badge = "+3", progress = 50, watched = true) to PosterCardViewState("Title", "", false, false, 0, false, "", false, true)),
            "no poster" to (model(posterUrl = null) to PosterCardViewState("Title", "", false, true, 0, false, "", false, false)),
            "blank poster" to (model(posterUrl = "") to PosterCardViewState("Title", "", false, true, 0, false, "", false, false)),
        )
        cases.forEach { (name, case) -> assertEquals(name, case.second, case.first.toViewState()) }
    }
}
