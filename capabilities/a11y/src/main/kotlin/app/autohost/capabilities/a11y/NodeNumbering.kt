package app.autohost.capabilities.a11y

import app.autohost.core.model.UiNode

/**
 * A snapshot is one flat list in which a node's [UiNode.index] is its position and [UiNode.parent] is the position of its
 * parent: [A11ySnapshot.infoAt] looks the live handle up by that position and the selector engine walks parents the same way.
 * [UiTreeBuilder] numbers each window's tree from 0, so when a dialog or popup is read together with the page behind it the
 * second tree has to be shifted to start where the first one ended. Without that, "node 3" names two nodes and an action
 * aimed at the dialog lands on the page.
 */
object NodeNumbering {

    /** [tree] renumbered so that its first node sits at position [offset] of the merged list; roots (parent -1) stay roots. */
    fun shift(tree: List<UiNode>, offset: Int): List<UiNode> {
        if (offset == 0) return tree
        return tree.map { it.copy(index = it.index + offset, parent = if (it.parent < 0) it.parent else it.parent + offset) }
    }
}
