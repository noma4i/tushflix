package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class VectorColorsTest {

    /** A3: AGP renders these vectors to PNG for API 23, and a colour reference turns black there. */
    @Test
    fun renderedVectorsHoldLiteralColours() {
        val found = File("src/main/res/drawable").walk()
            .filter { it.extension == "xml" }
            .map { it.name to markup(it) }
            .filter { (_, xml) -> "<vector" in xml && ("android:fillType" in xml || "<gradient" in xml) }
            .filter { (_, xml) -> "@color/" in xml }
            .map { (name, _) -> name }
            .toList()
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun brandMarkColoursMatchColorsXml() {
        val palette = Regex("""<color name="(\w+)">(#[0-9a-fA-F]+)</color>""")
            .findAll(File("src/main/res/values/colors.xml").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }
        val used = Regex("""Color="(#[0-9a-fA-F]+)"""")
            .findAll(markup(File("src/main/res/drawable/brand_mark.xml")))
            .map { it.groupValues[1] }
            .toSet()
        val brand = listOf("brand_cream", "brand_orange", "accent", "accent_pressed")
            .map { palette.getValue("tushflix_$it") }
        // #100f18 is the inside of the can from the source SVG, not a palette colour.
        assertEquals(brand.toSet(), used - "#100f18")
    }

    private fun markup(file: File): String =
        file.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
}
