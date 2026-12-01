package app.autohost.ui2.macro

import app.autohost.core.common.AhJson
import app.autohost.core.model.Bounds
import app.autohost.core.model.Selector
import app.autohost.core.model.SelectorEngine
import app.autohost.core.model.UiNode
import app.autohost.runtime.flow.FlowParser
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-N2: what the list of a screen's elements shows, and that the way chosen to find a picked element is the way the real
 * flow parser and the real selector engine find exactly that element again (the same pipeline a saved macro runs).
 */
class ElementPickerTest {

    private val app = "com.example.app"
    private val longWords = "A very long message that keeps going and going well past sixty characters so nobody would match on it"

    private fun node(
        index: Int,
        parent: Int,
        bounds: Bounds,
        cls: String,
        text: String = "",
        desc: String = "",
        id: String = "",
        flags: Set<String> = setOf("visible"),
    ) = UiNode(index, parent, if (parent < 0) 0 else 1, app, cls, id, text, desc, bounds, flags)

    private val view = "android.view.View"
    private val textView = "android.widget.TextView"
    private val button = "android.widget.Button"
    private val imageButton = "android.widget.ImageButton"
    private val clickable = setOf("visible", "clickable")

    /** A compose screen on a 1080 x 2400 display, in snapshot order (position = index). */
    private val screen = listOf(
        node(0, -1, Bounds(0, 0, 1080, 2400), "android.widget.FrameLayout"),
        node(1, 0, Bounds(0, 0, 1080, 200), "android.widget.LinearLayout"),
        node(2, 1, Bounds(40, 60, 500, 140), textView, text = "Compose", id = "com.example.app:id/title"),
        node(3, 1, Bounds(900, 60, 1040, 140), imageButton, desc = "Send", id = "com.example.app:id/send_button", flags = clickable),
        node(4, 0, Bounds(40, 300, 1040, 420), "android.widget.EditText", id = "com.example.app:id/to_field", flags = setOf("visible", "editable")),
        node(5, 0, Bounds(40, 600, 300, 700), button, text = "Attach", flags = clickable),
        node(6, 0, Bounds(400, 600, 660, 700), button, text = "Attach", flags = clickable),
        node(7, 0, Bounds(40, 800, 1040, 900), "android.widget.Switch", text = "Save draft", flags = setOf("visible", "clickable", "checkable")),
        node(8, 0, Bounds(40, 950, 500, 1000), textView, text = "Hidden", flags = emptySet()),
        node(9, 0, Bounds(40, 1000, 1040, 1100), "android.widget.EditText", flags = setOf("visible", "editable", "password")),
        node(10, 0, Bounds(0, 0, 0, 0), textView, text = "Zero"),
        node(11, 0, Bounds(40, 1200, 1040, 1500), textView, text = longWords),
        node(12, 0, Bounds(40, 2200, 200, 2350), imageButton, flags = clickable),
        node(13, 0, Bounds(40, 1600, 1040, 1700), textView, text = "Line one\nLine two"),
        node(14, 0, Bounds(40, 1800, 1040, 1900), "android.widget.LinearLayout", flags = clickable),
        node(15, 14, Bounds(100, 1820, 400, 1880), textView, text = "Settings"),
        node(16, 0, Bounds(700, 2200, 900, 2350), imageButton, desc = "Attach file", flags = clickable),
    )

    private fun row(index: Int) = ElementPicker.rows(screen).first { it.node.index == index }

    @Test fun `the list shows what a person recognises with the top of the screen first`() {
        assertEquals(listOf(2, 3, 4, 5, 6, 7, 11, 13, 15, 12, 16), ElementPicker.rows(screen).map { it.node.index })
    }

    @Test fun `hidden password empty and bare container elements are left out`() {
        val shown = ElementPicker.rows(screen).map { it.node.index }
        assertFalse("the window root", 0 in shown)
        assertFalse("a container with nothing to say", 1 in shown)
        assertFalse("not visible to the person", 8 in shown)
        assertFalse("a password field", 9 in shown)
        assertFalse("no size", 10 in shown)
        assertFalse("a tappable wrapper whose named child is listed instead", 14 in shown)
    }

    @Test fun `a row says what it is and where it is on the screen`() {
        assertEquals("text · top left", row(2).detail)
        assertEquals("icon button · top right", row(3).detail)
        assertEquals("text field · top", row(4).detail)
        assertEquals("button · top left", row(5).detail)
        assertEquals("switch or tick box · middle", row(7).detail)
        assertEquals("text · bottom", row(13).detail)
        assertEquals("icon button · bottom left", row(12).detail)
    }

    @Test fun `every row has a short readable title`() {
        assertEquals("Compose", row(2).title)
        assertEquals("the description when there are no words", "Send", row(3).title)
        assertEquals("what it is when nothing names it", "Text field", row(4).title)
        assertEquals("Icon button", row(12).title)
        assertEquals("line breaks become spaces", "Line one Line two", row(13).title)
        assertEquals(40, row(11).title.length)
        assertTrue(row(11).title.endsWith("…"))
        assertTrue(ElementPicker.rows(screen).none { '\n' in it.title })
    }

    @Test fun `a screen with many elements shows only the first rows`() {
        val many = listOf(node(0, -1, Bounds(0, 0, 1080, 2400), "android.widget.FrameLayout")) +
            (1..100).map { node(it, 0, Bounds(0, it * 20, 1080, it * 20 + 18), textView, text = "Item $it") }
        val rows = ElementPicker.rows(many)
        assertEquals(ElementPicker.MAX_ROWS, rows.size)
        assertEquals("Item 1", rows.first().title)
        assertEquals("Item ${ElementPicker.MAX_ROWS}", rows.last().title)
    }

    @Test fun `an empty screen has no rows`() {
        assertTrue(ElementPicker.rows(emptyList()).isEmpty())
    }

    // ---- turning a chosen row into a way of finding it ----

    @Test fun `an element with a name from the app is found by that name`() {
        val p = ElementPicker.describe(screen[3], screen)!!
        assertEquals(PickedElement("send_button", FindOptions(by = FindBy.ID), "Send", 1), p)
        assertEquals("title", ElementPicker.describe(screen[2], screen)!!.value)
        assertEquals(FindBy.ID, ElementPicker.describe(screen[4], screen)!!.find.by)
    }

    @Test fun `without a name from the app the description is used and then the words`() {
        val byDescription = ElementPicker.describe(screen[16], screen)!!
        assertEquals(PickedElement("Attach file", FindOptions(by = FindBy.DESCRIPTION), "Attach file", 1), byDescription)
        val byWords = ElementPicker.describe(screen[7], screen)!!
        assertEquals(PickedElement("Save draft", FindOptions(by = FindBy.WORDS), "Save draft", 1), byWords)
    }

    @Test fun `two elements that look the same are told apart by their number`() {
        val first = ElementPicker.describe(screen[5], screen)!!
        val second = ElementPicker.describe(screen[6], screen)!!
        assertEquals("Attach", first.value)
        assertEquals(2, first.matches)
        assertEquals(1, first.find.nth)
        assertEquals("Attach", second.value)
        assertEquals(2, second.matches)
        assertEquals(2, second.find.nth)
    }

    @Test fun `an element with nothing steady to go by cannot be picked`() {
        assertNull("long words are usually content that changes", ElementPicker.describe(screen[11], screen))
        assertNull("nothing names it", ElementPicker.describe(screen[12], screen))
        assertNull("words over two lines", ElementPicker.describe(screen[13], screen))
    }

    @Test fun `a name that is not a plain app name is never used as one`() {
        val odd = screen + node(17, 0, Bounds(40, 2000, 300, 2100), button, text = "Pay", id = "com.example.app:id/has space!", flags = clickable)
        val p = ElementPicker.describe(odd[17], odd)!!
        assertEquals(FindBy.WORDS, p.find.by)
        assertEquals("Pay", p.value)
    }

    @Test fun `every pick finds the picked element again through a saved macro`() {
        val unresolved = mutableSetOf<Int>()
        for (row in ElementPicker.rows(screen)) {
            val p = ElementPicker.describe(row.node, screen)
            if (p == null) {
                unresolved += row.node.index
                continue
            }
            val tap = MacroSteps.withTarget(MacroStep.Tap(app, ""), p.value, p.find)
            val compiled = (MacroCompiler.compile(Macro("Pick check", "charger_on", emptyMap(), listOf(tap)), 1L) as MacroResult.Ok).compiled
            val body = AhJson.json.parseToJsonElement(compiled.flowJson).jsonObject["steps"]!!.jsonArray[0].jsonObject["tapOn"]!!.jsonObject
            val found = find(body)
            assertNotNull("${row.title} is found at all", found.firstOrNull())
            assertEquals("the macro taps ${row.title}", row.node.index, found.first())
        }
        assertEquals("the rows that cannot be picked", setOf(11, 12, 13), unresolved)
    }

    private fun find(body: JsonObject): List<Int> {
        val wire = FlowParser.toWireSelector(JsonObject(body.filterKeys { it in setOf("text", "desc", "id", "index") }))
        return SelectorEngine.findAll(screen, AhJson.json.decodeFromJsonElement(Selector.serializer(), wire)).map { it.index }
    }

    // ---- the sentence that confirms a pick ----

    @Test fun `the confirmation names the element and how it is found`() {
        val p = ElementPicker.describe(screen[3], screen)!!
        assertEquals("Picked \"Send\". AutoHost will find it by its name in the app.", ElementPicker.confirmation(p))
        val words = ElementPicker.describe(screen[7], screen)!!
        assertEquals("Picked \"Save draft\". AutoHost will find it by the words on it.", ElementPicker.confirmation(words))
        val description = ElementPicker.describe(screen[16], screen)!!
        assertEquals("Picked \"Attach file\". AutoHost will find it by its description.", ElementPicker.confirmation(description))
    }

    @Test fun `the confirmation says which one when the screen shows several alike`() {
        val second = ElementPicker.describe(screen[6], screen)!!
        assertEquals(
            "Picked \"Attach\". AutoHost will find it by the words on it. The screen shows 2 like it; this is number 2.",
            ElementPicker.confirmation(second),
        )
    }

    @Test fun `no sentence shows an id or a package name to an ordinary person`() {
        for (row in ElementPicker.rows(screen)) {
            val p = ElementPicker.describe(row.node, screen) ?: continue
            val shown = row.title + " " + row.detail + " " + ElementPicker.confirmation(p)
            assertFalse("no package name in [$shown]", app in shown)
            assertFalse("no id path in [$shown]", ":id/" in shown)
        }
    }
}
