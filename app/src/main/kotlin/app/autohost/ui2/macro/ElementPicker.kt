package app.autohost.ui2.macro

import app.autohost.core.common.AhJson
import app.autohost.core.model.Bounds
import app.autohost.core.model.Selector
import app.autohost.core.model.SelectorEngine
import app.autohost.core.model.UiNode
import app.autohost.runtime.flow.FlowParseException
import app.autohost.runtime.flow.FlowParser

/** One line of the list of what AutoHost saw on a screen: [title] is what a person recognises, [detail] says what it is and where. */
data class ScreenElement(val node: UiNode, val title: String, val detail: String)

/**
 * What picking an element gives a step: [value] and [find] say how to look for it, [title] is how to name it to a person, and
 * [matches] is how many elements on that screen the same [value] finds (more than one means [FindOptions.nth] tells them apart).
 */
data class PickedElement(val value: String, val find: FindOptions, val title: String, val matches: Int)

/**
 * INT-N2: turns the accessibility nodes AutoHost saw on a screen into a short list a person can choose from ([rows]) and turns
 * the chosen node into the most reliable way to find it again ([describe]). No phone is needed: it only reads [UiNode]s.
 *
 * "Most reliable" is decided by the real selector engine, not by guessing: each way of looking (the app's own name for the
 * element, its description, its words) is compiled by [MacroCompiler.findKeys], parsed by the flow parser and run on the same
 * snapshot; a way that finds exactly the chosen node wins, and when only a repeated way exists, the number of the match
 * (counted the way the macro counts it) is part of the answer.
 */
object ElementPicker {

    /** The most rows the list shows; a screen with more is better searched by typing the words. */
    const val MAX_ROWS = 40

    /** The longest words or description a pick relies on: anything longer is usually content that changes (a message, a caption). */
    const val MAX_VALUE = 60

    private const val MAX_TITLE = 40
    private val WHITESPACE = Regex("\\s+")

    /** One thing from the screen as a row, the same words the list uses (for a thing tapped on the screen map). */
    fun element(node: UiNode, all: List<UiNode>): ScreenElement =
        ScreenElement(node, titleOf(node), kindOf(node) + " · " + placeOf(node, screenOf(all)))

    /** The elements worth listing, top of the screen first: visible, and either named (words or description) or something to tap or type in. */
    fun rows(nodes: List<UiNode>): List<ScreenElement> {
        val screen = screenOf(nodes)
        val covered = ancestorsOfNamed(nodes)
        return nodes.asSequence()
            .filter { listable(it) }
            // a bare container around a named element is the same thing to a person; tapping the named one reaches it
            .filter { isNamed(it) || it.index !in covered }
            .map { ScreenElement(it, titleOf(it), kindOf(it) + " · " + placeOf(it, screen)) }
            .sortedWith(compareBy({ it.node.bounds.t }, { it.node.bounds.l }))
            .take(MAX_ROWS)
            .toList()
    }

    /** The way to find [node] again on a screen that looks like [all], or null when no reliable way exists. */
    fun describe(node: UiNode, all: List<UiNode>): PickedElement? {
        var repeated: PickedElement? = null
        for ((way, value) in candidates(node)) {
            val nth = positionOf(node, way, value, all) ?: continue
            val matches = nodesFor(value, FindOptions(by = way), all).size
            val picked = PickedElement(value, FindOptions(by = way, part = false, nth = nth), titleOf(node), matches)
            if (nth == 1 && matches == 1) return picked
            if (repeated == null) repeated = picked
        }
        return repeated
    }

    /** How a pick will be found, for the sentence that confirms it. */
    fun howFound(by: FindBy): String = when (by) {
        FindBy.WORDS -> "the words on it"
        FindBy.DESCRIPTION -> "its description"
        FindBy.ID -> "its name in the app"
    }

    /** The sentence that confirms a pick: what was chosen, how it will be found, and which one when the screen shows several alike. */
    fun confirmation(p: PickedElement): String {
        val which = if (p.matches > 1) " The screen shows ${p.matches} like it; this is number ${p.find.nth}." else ""
        return "Picked \"${p.title}\". AutoHost will find it by ${howFound(p.find.by)}.$which"
    }

    // ---- the ways of looking, most reliable first ----

    /** The app's own name for the element, then its description, then its words; each only when it is short and usable. */
    private fun candidates(node: UiNode): List<Pair<FindBy, String>> = buildList {
        shortId(node.id)?.let { add(FindBy.ID to it) }
        oneLine(node.desc)?.let { add(FindBy.DESCRIPTION to it) }
        oneLine(node.text)?.let { add(FindBy.WORDS to it) }
    }

    private fun shortId(id: String): String? {
        val short = id.substringAfter(":id/", id).trim()
        return short.takeIf { it.isNotEmpty() && MacroCompiler.isElementId(it) }
    }

    private fun oneLine(value: String): String? {
        val t = value.trim()
        return t.takeIf { it.isNotEmpty() && it.length <= MAX_VALUE && '\n' !in it }
    }

    /**
     * Which match [node] is for this way of looking, counted the way a macro counts (1 = the first, no number needed), or null
     * when the macro could not reach it this way.
     */
    private fun positionOf(node: UiNode, by: FindBy, value: String, all: List<UiNode>): Int? {
        if (nodesFor(value, FindOptions(by = by), all).firstOrNull()?.index == node.index) return 1
        for (nth in 2..MacroCompiler.MAX_NTH) {
            val found = nodesFor(value, FindOptions(by = by, nth = nth), all)
            // past the last match nothing is found any more
            if (found.isEmpty()) return null
            if (found.size == 1 && found[0].index == node.index) return nth
        }
        return null
    }

    /** What the macro would find on [all] for [value]: the real keys, the real flow parser, the real engine. */
    private fun nodesFor(value: String, find: FindOptions, all: List<UiNode>): List<UiNode> = try {
        val wire = FlowParser.toWireSelector(MacroCompiler.findKeys(value, find))
        SelectorEngine.findAll(all, AhJson.json.decodeFromJsonElement(Selector.serializer(), wire))
    } catch (e: FlowParseException) {
        emptyList()
    } catch (e: IllegalArgumentException) {
        emptyList()
    }

    // ---- the list ----

    private fun listable(n: UiNode): Boolean =
        "visible" in n.flags && "password" !in n.flags && n.bounds.width > 0 && n.bounds.height > 0 && (isNamed(n) || interactive(n))

    private fun isNamed(n: UiNode): Boolean = n.text.isNotBlank() || n.desc.isNotBlank()

    private fun interactive(n: UiNode): Boolean = "clickable" in n.flags || "editable" in n.flags || "checkable" in n.flags

    /** The index of every node that has a named node somewhere below it. */
    private fun ancestorsOfNamed(nodes: List<UiNode>): Set<Int> {
        val covered = HashSet<Int>()
        for (n in nodes) {
            if (!isNamed(n)) continue
            var p = n.parent
            // an ancestor that is already covered has all of its own ancestors covered too
            while (p >= 0 && covered.add(p)) p = nodes.getOrNull(p)?.parent ?: -1
        }
        return covered
    }

    private fun titleOf(n: UiNode): String =
        shorten(n.text) ?: shorten(n.desc) ?: kindOf(n).replaceFirstChar { it.uppercase() }

    private fun shorten(value: String): String? {
        val t = value.trim().replace(WHITESPACE, " ")
        if (t.isEmpty()) return null
        return if (t.length <= MAX_TITLE) t else t.take(MAX_TITLE - 1) + "…"
    }

    private fun kindOf(n: UiNode): String = when {
        "editable" in n.flags || n.cls.endsWith("EditText") -> "text field"
        "checkable" in n.flags -> "switch or tick box"
        n.cls.endsWith("ImageButton") -> "icon button"
        n.cls.endsWith("Button") || "clickable" in n.flags -> "button"
        n.cls.endsWith("ImageView") -> "image"
        n.text.isNotBlank() -> "text"
        else -> "item"
    }

    /** Where on the screen the element is, in thirds: "top left", "bottom", "middle". */
    private fun placeOf(n: UiNode, screen: Bounds): String {
        val w = screen.width
        val h = screen.height
        if (w <= 0 || h <= 0) return "on the screen"
        val x = n.bounds.centerX - screen.l
        val y = n.bounds.centerY - screen.t
        val col = if (x * 3 < w) 0 else if (x * 3 < 2 * w) 1 else 2
        val row = if (y * 3 < h) 0 else if (y * 3 < 2 * h) 1 else 2
        val vertical = listOf("top", "middle", "bottom")[row]
        val horizontal = listOf("left", "middle", "right")[col]
        return when {
            row == 1 && col == 1 -> "middle"
            row == 1 -> horizontal
            col == 1 -> vertical
            else -> "$vertical $horizontal"
        }
    }

    /** The screen's rectangle: the window roots when there are any, else everything seen. */
    private fun screenOf(nodes: List<UiNode>): Bounds {
        val roots = nodes.filter { it.parent < 0 }.ifEmpty { nodes }
        if (roots.isEmpty()) return Bounds(0, 0, 0, 0)
        return Bounds(roots.minOf { it.bounds.l }, roots.minOf { it.bounds.t }, roots.maxOf { it.bounds.r }, roots.maxOf { it.bounds.b })
    }
}
