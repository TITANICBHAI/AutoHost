package app.autohost.ui2.macro

import app.autohost.core.model.Bounds
import app.autohost.core.model.UiNode

/**
 * The captured screen as a map: where each thing AutoHost saw sits, and which one is under a finger. Pure rules over
 * [UiNode]s, so they are tested without a phone; [ScreenMapPicker] only draws the answers.
 */
object ScreenMap {

    /**
     * The rectangle the map stands for: the whole screen as it was at the capture ([width] by [height]), so that everything
     * sits where the person saw it. Without that size, from the top left corner to the farthest thing seen.
     */
    fun frame(nodes: List<UiNode>, width: Int, height: Int): Bounds = when {
        width > 0 && height > 0 -> Bounds(0, 0, width, height)
        else -> Bounds(0, 0, nodes.maxOfOrNull { it.bounds.r } ?: 0, nodes.maxOfOrNull { it.bounds.b } ?: 0)
    }

    /** Everything worth drawing: visible, with a size, and at least partly inside [frame]. In the order it was read. */
    fun drawn(nodes: List<UiNode>, frame: Bounds): List<UiNode> = nodes.filter {
        "visible" in it.flags && it.bounds.width > 0 && it.bounds.height > 0 &&
            it.bounds.r > frame.l && it.bounds.l < frame.r && it.bounds.b > frame.t && it.bounds.t < frame.b
    }

    /** The words drawn inside a box. A password field never shows anything. */
    fun label(node: UiNode): String =
        if ("password" in node.flags) "" else node.text.ifBlank { node.desc }.trim().replace('\n', ' ')

    /** True when the thing has words, or a name from its app, or can be tapped or typed in: what a person usually aims at. */
    fun meaningful(node: UiNode): Boolean =
        node.text.isNotBlank() || node.desc.isNotBlank() || node.id.isNotBlank() ||
            "clickable" in node.flags || "editable" in node.flags || "checkable" in node.flags

    /**
     * The thing under the point ([x], [y], in screen pixels): the smallest meaningful one, and only when there is none, the
     * smallest of any kind. Between two of one size the deeper one wins, since it is drawn on top. Password fields are never
     * picked. Null when nothing is there.
     */
    fun hit(nodes: List<UiNode>, frame: Bounds, x: Int, y: Int): UiNode? {
        val under = drawn(nodes, frame).filter {
            "password" !in it.flags && x >= it.bounds.l && x < it.bounds.r && y >= it.bounds.t && y < it.bounds.b
        }
        val pool = under.filter { meaningful(it) }.ifEmpty { under }
        return pool.minWithOrNull(compareBy<UiNode> { area(it.bounds) }.thenByDescending { it.depth }.thenByDescending { it.index })
    }

    /**
     * For a thing AutoHost has no steady way to find again, the closest one it can: first the smallest around it, then one
     * inside it, then one right beside it. Nothing bigger than [MAX_SUGGESTED_PERCENT] of the screen is offered, because
     * tapping such a thing would not land where the person pointed. Null when nothing fits.
     */
    fun nearby(nodes: List<UiNode>, frame: Bounds, target: UiNode): UiNode? {
        val screenArea = area(frame)
        if (screenArea <= 0L) return null
        val box = target.bounds
        val others = drawn(nodes, frame).filter {
            it.index != target.index && "password" !in it.flags && area(it.bounds) * 100 <= screenArea * MAX_SUGGESTED_PERCENT
        }
        val around = others.filter { contains(it.bounds, box) }.sortedBy { area(it.bounds) }
        val inside = others.filter { contains(box, it.bounds) && !contains(it.bounds, box) }.sortedBy { distance(it.bounds, box) }
        // "beside" is judged by the space between the two edges: a long name starts close to its icon but ends far from it
        val reach = maxOf(box.width, box.height)
        val beside = others.filter { gap(it.bounds, box) <= reach }
            .sortedWith(compareBy<UiNode> { gap(it.bounds, box) }.thenBy { distance(it.bounds, box) })
        return (around.asSequence() + inside.asSequence() + beside.asSequence())
            .firstOrNull { ElementPicker.describe(it, nodes) != null }
    }

    private fun area(b: Bounds): Long = b.width.toLong() * b.height.toLong()

    private fun contains(outer: Bounds, inner: Bounds): Boolean =
        outer.l <= inner.l && outer.t <= inner.t && outer.r >= inner.r && outer.b >= inner.b

    /** The empty space between two boxes, across or down, whichever is wider; 0 when they touch or overlap. */
    private fun gap(a: Bounds, b: Bounds): Int = maxOf(0, a.l - b.r, b.l - a.r, a.t - b.b, b.t - a.b)

    /** Squared distance between the two middles. */
    private fun distance(a: Bounds, b: Bounds): Long {
        val dx = (a.centerX - b.centerX).toLong()
        val dy = (a.centerY - b.centerY).toLong()
        return dx * dx + dy * dy
    }

    const val MAX_SUGGESTED_PERCENT = 40
}
