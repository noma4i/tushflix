package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class WideTileTest {

    private fun model(
        imageUrl: String? = "https://img/t.jpg",
        iconRes: Int? = null,
        kicker: String? = null,
        meta: String? = null,
        progress: Int? = null,
        watched: Boolean = false,
        logoMode: Boolean = false,
    ) = WideTileModel("k", imageUrl, iconRes, kicker, "Title", meta, progress, watched, logoMode)

    private fun state(
        kicker: String = "",
        meta: String = "",
        imageVisible: Boolean = true,
        imageFit: Boolean = false,
        scrimVisible: Boolean = true,
        iconVisible: Boolean = false,
        progress: Int = 0,
        progressVisible: Boolean = false,
        checkVisible: Boolean = false,
    ) = WideTileViewState(
        kicker, kicker.isNotBlank(), "Title", meta, meta.isNotBlank(),
        imageVisible, imageFit, scrimVisible, iconVisible, progress, progressVisible, checkVisible,
    )

    @Test
    fun viewStateByModel() {
        val cases = listOf(
            "image" to (model() to state()),
            "kicker and meta" to (model(kicker = "Seria 3", meta = "45 min") to state(kicker = "Seria 3", meta = "45 min")),
            "progress" to (model(progress = 30) to state(progress = 30, progressVisible = true)),
            "watched replaces progress" to (model(progress = 30, watched = true) to state(checkVisible = true)),
            "no image with icon" to (model(imageUrl = null, iconRes = 7) to state(imageVisible = false, scrimVisible = false, iconVisible = true)),
            "no image no icon" to (model(imageUrl = "") to state(imageVisible = false, scrimVisible = false)),
            "logo mode" to (model(logoMode = true) to state(imageFit = true, scrimVisible = false)),
            "logo mode without image" to (model(imageUrl = null, logoMode = true) to state(imageVisible = false, scrimVisible = false)),
        )
        cases.forEach { (name, case) -> assertEquals(name, case.second, case.first.toViewState()) }
    }
}
