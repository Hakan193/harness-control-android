package io.harnesscontrol.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource

/** 0.9.4: the keyboard opens ONLY when the user taps into a field; never by scrolling (also fast, also at the end of the list), by the start of an answer, or after sending when he had closed it. */
object KeyboardRule {
    /** A pull on the list closes a keyboard that is up when the finger goes down (towards older messages); it never opens one. */
    fun closesOnDrag(imeVisible: Boolean, fingerDy: Float) = imeVisible && fingerDy > 0f

    /** The keyboard went away (closed by the user: back, swipe, key): the field gives up the focus, so that nothing can bring the keyboard up again but a tap. */
    fun releasesFocus(wasVisible: Boolean, visible: Boolean) = wasVisible && !visible
}

/** Replaces the library's keyboard scroll (`imeNested…`): that one also PULLS the keyboard up when the list is dragged or flung past its end. This one only closes. */
class KeyboardCloseOnDrag(private val imeVisible: () -> Boolean, private val close: () -> Unit) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && KeyboardRule.closesOnDrag(imeVisible(), available.y)) close()
        return Offset.Zero
    }
}
