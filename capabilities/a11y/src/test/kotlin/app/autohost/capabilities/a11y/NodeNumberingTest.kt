package app.autohost.capabilities.a11y

import app.autohost.core.model.Bounds
import app.autohost.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-N2a: a snapshot that merges a page and a dialog keeps every node's number equal to its position. */
class NodeNumberingTest {

    private fun node(index: Int, parent: Int, depth: Int, text: String) = UiNode(
        index = index, parent = parent, depth = depth, pkg = "com.example", cls = "android.widget.TextView", id = "",
        text = text, desc = "", bounds = Bounds(0, index * 10, 100, index * 10 + 10), flags = setOf("visible"),
    )

    /** A page as the tree builder numbers it: a root, a column under it and two labels under the column. */
    private fun page() = listOf(node(0, -1, 0, "page"), node(1, 0, 1, "column"), node(2, 1, 2, "Save"), node(3, 1, 2, "Cancel"))

    /** A dialog read after the page: its own tree starts at 0 again. */
    private fun dialog() = listOf(node(0, -1, 0, "dialog"), node(1, 0, 1, "Discard changes?"), node(2, 0, 1, "Discard"))

    @Test
    fun `the first tree keeps its numbers`() {
        val tree = page()
        assertSame(tree, NodeNumbering.shift(tree, 0))
    }

    @Test
    fun `a second tree starts where the first one ended and its parents follow`() {
        val shifted = NodeNumbering.shift(dialog(), 4)
        assertEquals(listOf(4, 5, 6), shifted.map { it.index })
        assertEquals(listOf(-1, 4, 4), shifted.map { it.parent })
        // only the numbers change
        assertEquals(dialog().map { it.text }, shifted.map { it.text })
        assertEquals(dialog().map { it.depth }, shifted.map { it.depth })
    }

    @Test
    fun `two windows merged number every node by its position`() {
        val merged = page() + NodeNumbering.shift(dialog(), page().size)
        merged.forEachIndexed { position, n -> assertEquals("node at position $position", position, n.index) }
        // every parent comes before its child and one level up, also across the join
        merged.filter { it.parent >= 0 }.forEach { n ->
            assertTrue("parent of ${n.text} comes first", n.parent < n.index)
            assertEquals("parent of ${n.text} is one level up", n.depth - 1, merged[n.parent].depth)
        }
        // the live handle is looked up by position: the dialog's Discard must come back as itself, not as a node of the page
        val discard = merged.first { it.text == "Discard" }
        assertEquals("Discard", merged[discard.index].text)
    }

    @Test
    fun `a plain merge would give two nodes the same number`() {
        // the bug this guards against: without the shift, 0, 1 and 2 each name a page node and a dialog node
        val plain = page() + dialog()
        assertEquals(2, plain.count { it.index == 2 })
    }
}
