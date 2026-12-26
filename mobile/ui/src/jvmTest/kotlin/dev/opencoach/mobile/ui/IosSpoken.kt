package dev.opencoach.mobile.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot

/**
 * What VoiceOver gets from a page on iOS, read from the JVM's unmerged tree. The JVM's merged tree is not that: iOS builds the stops and
 * their labels itself (Compose 1.12.2: `Accessibility.ios.kt` and `SemanticsNodeUtils.ios.kt`), and these are its rules.
 */
@OptIn(ExperimentalTestApi::class)
internal object IosSpoken {
    private val nbsp = Char(0xA0)

    /**
     * A node's own words. `hideFromAccessibility` does not count here: under a part that is a stop itself iOS takes every child
     * (`traverseChildren` does not flatten there), a hidden text too.
     */
    fun own(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(", ")?.takeIf { it.isNotBlank() }
            ?: node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }?.filter { it.isNotBlank() }?.joinToString(", ")?.takeIf { it.isNotEmpty() }

    /** The nodes under [node] (a node of the unmerged tree); a node that clears its semantics has nothing under it. */
    private fun children(node: SemanticsNode): List<SemanticsNode> = if (node.config.isClearingSemantics) emptyList() else node.children

    /** What iOS reads under [node], itself left out. */
    fun under(node: SemanticsNode): List<String> = children(node).flatMap { listOfNotNull(own(it)) + under(it) }

    /** The label iOS gives VoiceOver for a merged part: its own words, then those of the nodes under it, at most five. */
    fun label(node: SemanticsNode): String = (listOfNotNull(own(node)) + under(node)).take(5).joinToString(", ").replace(nbsp, ' ')

    fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + children(node).flatMap { all(it) }

    fun nodes(test: ComposeUiTest) = all(test.onRoot(useUnmergedTree = true).fetchSemanticsNode())

    private val actions = listOf(
        SemanticsActions.RequestFocus, SemanticsActions.OnClick, SemanticsActions.OnLongClick, SemanticsActions.SetProgress, SemanticsActions.SetText,
        SemanticsActions.InsertTextAtCursor, SemanticsActions.SetSelection, SemanticsActions.OnImeAction, SemanticsActions.CopyText, SemanticsActions.CutText,
        SemanticsActions.PasteText, SemanticsActions.Expand, SemanticsActions.Collapse, SemanticsActions.Dismiss, SemanticsActions.CustomActions,
    )
    private val words = listOf(
        SemanticsProperties.ContentDescription, SemanticsProperties.EditableText, SemanticsProperties.Text, SemanticsProperties.StateDescription,
        SemanticsProperties.ToggleableState, SemanticsProperties.Selected, SemanticsProperties.ProgressBarRangeInfo,
    )

    private fun speaks(node: SemanticsNode) = words.any { it in node.config }
    private fun acts(node: SemanticsNode) = actions.any { it in node.config }

    /**
     * iOS' `canBeAccessibilityElement`: whether VoiceOver stops on [node]. Two of its rules bite: `hideFromAccessibility` hides the node it
     * stands on and nothing under it, and a node with words of its own that does not merge is a stop only when no node stands under it.
     */
    fun isStop(node: SemanticsNode): Boolean {
        if (SemanticsProperties.HideFromAccessibility in node.config) return false
        if (node.config.isMergingSemanticsOfDescendants) return true
        val hasChildren = children(node).isNotEmpty()
        val above = generateSequence(node.parent) { it.parent }
        if (acts(node)) {
            return speaks(node) || hasChildren && above.takeWhile { it.config.getOrNull(SemanticsProperties.IsTraversalGroup) != true }.any { it.config.isMergingSemanticsOfDescendants }
        }
        if (!speaks(node)) return false
        for (a in above) {
            if (a.config.isMergingSemanticsOfDescendants) return false
            if (hasChildren && speaks(a)) return false
            if (a.config.getOrNull(SemanticsProperties.IsTraversalGroup) == true) return true
            if (acts(a)) return !isStop(a)
        }
        return !hasChildren
    }

    /** The labels of the merged parts that stand inside another merged part: iOS stops on both. */
    fun nested(test: ComposeUiTest): List<String> = nodes(test).filter { n ->
        n.config.isMergingSemanticsOfDescendants && generateSequence(n.parent) { it.parent }.any { it.config.isMergingSemanticsOfDescendants }
    }.map { label(it) }

    /**
     * The labels of the page's stops, top to bottom as the tree has them. Only a merged part or a button takes the words under it into its
     * label; a named group (a range control) keeps its own name, and what stands in it are stops of their own (seen on the iOS 27.3 simulator).
     */
    fun stops(test: ComposeUiTest): List<String> =
        nodes(test).filter { isStop(it) }.map { if (it.config.isMergingSemanticsOfDescendants) label(it) else own(it).orEmpty().replace(nbsp, ' ') }.map { it.trim() }.filter { it.isNotEmpty() }
}
