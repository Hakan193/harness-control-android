package io.harnesscontrol.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.harnesscontrol.app.core.ImeTranslator
import io.harnesscontrol.app.core.TermOut

/**
 * The view the on-screen keyboard types into. The terminal library's own input view declares "no text field", and
 * Samsung's and several other keyboards then send nothing useful. This one declares a plain text field without suggestions
 * (like Termux and ConnectBot), takes everything the keyboard sends, and hands it to [ImeTranslator].
 */
class TerminalInputView(context: Context) : View(context) {
    var translator: ImeTranslator = ImeTranslator()
    var sink: (List<TermOut>) -> Unit = {}

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // visible-password + no-suggestions: no autocorrect, no suggestion strip, keys are committed as typed
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS or EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return Connection()
    }

    private fun key(e: KeyEvent): Boolean {
        // letters are looked up without Ctrl/Alt: Ctrl+C must give "c", the translator makes the control code
        val unicode = e.getUnicodeChar(e.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv())
        val out = translator.keyDown(e.keyCode, unicode, e.metaState) ?: return false
        sink(out)
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = key(event) || super.onKeyDown(keyCode, event)

    private inner class Connection : BaseInputConnection(this, false) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean { sink(translator.commitText(text)); return true }
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean { sink(translator.setComposingText(text)); return true }
        override fun finishComposingText(): Boolean { sink(translator.finishComposingText()); return true }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean { sink(translator.deleteSurroundingText(beforeLength, afterLength)); return true }
        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean = deleteSurroundingText(beforeLength, afterLength)

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN) key(event)
            return true // ACTION_UP and anything unknown: swallowed, the keyboard must not think it failed
        }

        override fun performEditorAction(actionCode: Int): Boolean { sink(translator.keyDown(KeyEvent.KEYCODE_ENTER, 0, 0).orEmpty()); return true }
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = ""
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""
    }
}
