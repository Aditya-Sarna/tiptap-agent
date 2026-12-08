package club.tiptap.agent

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Eyes and hands of the agent. Reads the current screen as a numbered list of elements
 * and performs taps, typing and scrolling on them. It decides nothing by itself.
 */
class AgentAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: AgentAccessibilityService? = null
            private set

        private const val MAX_ELEMENTS = 150
        private const val MAX_TEXT = 80
    }

    private val elements = mutableMapOf<Int, AccessibilityNodeInfo>()

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun currentPackage(): String? = rootInActiveWindow?.packageName?.toString()

    fun launch(packageName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        startActivity(intent)
        return true
    }

    fun bringBack(packageName: String) {
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(it)
        }
    }

    /** The screen as text the model can read, e.g. `[7] button "Auto ₹142" (tap)`. */
    fun describeScreen(): String {
        elements.clear()
        val root = rootInActiveWindow ?: return "(screen not readable yet)"
        val lines = mutableListOf<String>()
        walk(root, lines)
        if (lines.isEmpty()) return "(no readable elements on screen)"
        return "app: ${root.packageName}\n" + lines.joinToString("\n")
    }

    private fun walk(node: AccessibilityNodeInfo, out: MutableList<String>) {
        if (elements.size >= MAX_ELEMENTS || !node.isVisibleToUser) return
        val text = label(node)
        val actions = buildList {
            if (node.isClickable || node.isLongClickable) add("tap")
            if (node.isEditable) add("type")
            if (node.isScrollable) add("scroll")
        }
        if (text.isNotBlank() || actions.isNotEmpty()) {
            val id = elements.size
            elements[id] = node
            val kind = node.className?.toString()?.substringAfterLast('.')?.lowercase() ?: "view"
            val acts = if (actions.isEmpty()) "" else " (${actions.joinToString()})"
            out += "[$id] $kind \"$text\"$acts"
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, out) }
    }

    private fun label(node: AccessibilityNodeInfo): String {
        val parts = listOfNotNull(node.text, node.contentDescription, node.hintText)
            .map { it.toString().trim() }.filter { it.isNotEmpty() }.distinct()
        return parts.joinToString(" | ").replace('\n', ' ').take(MAX_TEXT)
    }

    /** Text of the node and of everything inside it, used for the safety check. */
    private fun fullText(node: AccessibilityNodeInfo, depth: Int = 0): String {
        if (depth > 4) return ""
        val own = label(node)
        val kids = (0 until node.childCount).mapNotNull { node.getChild(it) }
            .joinToString(" ") { fullText(it, depth + 1) }
        return "$own $kids"
    }

    sealed interface Result {
        data class Ok(val message: String) : Result
        data class Error(val message: String) : Result
    }

    fun tap(id: Int): Result {
        val node = elements[id] ?: return Result.Error("No element [$id] on the last screen. Read the new screen.")
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        target ?: return tapByGesture(node)
        if (SafetyGuard.isForbidden(label(node), fullText(target))) {
            return Result.Error(
                "BLOCKED: [$id] looks like a book, confirm or pay button. Tip Tap never presses it; " +
                    "the user will. If everything else is filled in, call finish with status ready_for_payment."
            )
        }
        return if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) Result.Ok("Tapped [$id].")
        else Result.Error("Tap on [$id] did nothing.")
    }

    /** Some apps draw buttons that are not marked clickable; tap their centre instead. */
    private fun tapByGesture(node: AccessibilityNodeInfo): Result {
        if (SafetyGuard.isForbidden(fullText(node))) return Result.Error("BLOCKED: that element looks like a pay or book button.")
        val r = Rect().also { node.getBoundsInScreen(it) }
        val path = android.graphics.Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 60)
        val ok = dispatchGesture(
            android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build(), null, null
        )
        return if (ok) Result.Ok("Tapped the centre of that element.") else Result.Error("Could not tap that element.")
    }

    fun type(id: Int, value: String): Result {
        val node = elements[id] ?: return Result.Error("No element [$id] on the last screen.")
        if (!node.isEditable) return Result.Error("[$id] is not a text field. Tap the search box first, then read the screen again.")
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) Result.Ok("Typed into [$id].")
        else Result.Error("Could not type into [$id].")
    }

    fun scroll(down: Boolean): Result {
        val root = rootInActiveWindow ?: return Result.Error("Screen not readable.")
        val scrollable = findScrollable(root) ?: return Result.Error("Nothing on this screen scrolls.")
        val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return if (scrollable.performAction(action)) Result.Ok("Scrolled.") else Result.Error("Could not scroll further.")
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) node.getChild(i)?.let { c -> findScrollable(c)?.let { return it } }
        return null
    }

    fun back(): Result =
        if (performGlobalAction(GLOBAL_ACTION_BACK)) Result.Ok("Pressed back.") else Result.Error("Back failed.")
}
