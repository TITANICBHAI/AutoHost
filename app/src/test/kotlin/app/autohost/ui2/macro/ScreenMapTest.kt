package app.autohost.ui2.macro

import app.autohost.core.model.Bounds
import app.autohost.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The rules behind the screen map: what is drawn, what a finger selects, and what is offered for a thing with no name. */
class ScreenMapTest {

    private val pkg = "com.example.video"

    private fun node(
        index: Int,
        bounds: Bounds,
        text: String = "",
        flags: Set<String> = setOf("visible"),
        parent: Int = 0,
        depth: Int = 1,
        cls: String = "android.view.View",
    ) = UiNode(index, parent, depth, pkg, cls, "", text, "", bounds, flags)

    private val root = node(0, Bounds(0, 0, 1000, 2000), parent = -1, depth = 0, cls = "android.widget.FrameLayout")

    /** A named button, a bare view lying inside it, and a tappable icon with no name in a corner far from both. */
    private val button = node(1, Bounds(100, 100, 500, 200), text = "Create", flags = setOf("visible", "clickable"))
    private val spacer = node(2, Bounds(110, 110, 150, 150), parent = 1, depth = 2)
    private val icon = node(3, Bounds(800, 1800, 900, 1900), flags = setOf("visible", "clickable"))
    private val screen = listOf(root, button, spacer, icon)
    private val frame = Bounds(0, 0, 1000, 2000)

    @Test fun `given the screen size when framing then the map is the whole screen`() {
        assertEquals(Bounds(0, 0, 1080, 2400), ScreenMap.frame(screen, 1080, 2400))
    }

    @Test fun `given no screen size when framing then the farthest thing seen sets the edge`() {
        assertEquals(frame, ScreenMap.frame(screen, 0, 0))
    }

    @Test fun `given hidden empty and offscreen things when drawing then they are left out`() {
        val hidden = node(4, Bounds(0, 0, 10, 10), flags = emptySet())
        val empty = node(5, Bounds(10, 10, 10, 40))
        val offscreen = node(6, Bounds(0, 2100, 100, 2200))
        assertEquals(screen, ScreenMap.drawn(screen + hidden + empty + offscreen, frame))
    }

    @Test fun `given a bare view inside a button when tapped then the button is selected`() {
        assertEquals(button, ScreenMap.hit(screen, frame, 120, 120))
    }

    @Test fun `given only a bare container under the finger when tapped then it is selected`() {
        assertEquals(root, ScreenMap.hit(screen, frame, 50, 1000))
    }

    @Test fun `given a point outside everything when tapped then nothing is selected`() {
        assertNull(ScreenMap.hit(screen, frame, 1500, 100))
    }

    @Test fun `given two things of one size when tapped then the deeper one wins`() {
        val label = node(4, button.bounds, text = "Create now", parent = 1, depth = 2)
        assertEquals(label, ScreenMap.hit(screen + label, frame, 300, 150))
    }

    @Test fun `given a password field when tapped then it is not selected`() {
        val secret = node(4, Bounds(100, 500, 500, 600), flags = setOf("visible", "editable", "password"))
        assertEquals(root, ScreenMap.hit(screen + secret, frame, 200, 550))
        assertEquals("", ScreenMap.label(secret.copy(text = "hunter2")))
    }

    @Test fun `given an unnamed icon inside a named row when asked then the row is offered`() {
        val row = node(1, Bounds(0, 300, 1000, 450), text = "Downloads", flags = setOf("visible", "clickable"))
        val bare = node(2, Bounds(20, 320, 100, 400), parent = 1, depth = 2, flags = setOf("visible", "clickable"))
        assertEquals(row, ScreenMap.nearby(listOf(root, row, bare), frame, bare))
    }

    @Test fun `given an unnamed icon beside a name when asked then the name is offered`() {
        val name = node(1, Bounds(120, 320, 400, 400), text = "Downloads")
        val bare = node(2, Bounds(20, 320, 100, 400), flags = setOf("visible", "clickable"))
        assertEquals(name, ScreenMap.nearby(listOf(root, name, bare), frame, bare))
    }

    @Test fun `given nothing named close by when asked then nothing is offered`() {
        assertNull(ScreenMap.nearby(screen, frame, icon))
    }
}
