package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import io.harnesscontrol.app.chat.ChatRef

/**
 * Hook points of the chat screen for the other packages (voice, vault, start). Everything here is empty or "allow" until a package fills it in: ChatScreens.kt only
 * calls these functions, so a package changes its own function in this file and never has to touch ChatScreens.kt.
 */
class ChatSlotContext(
    val vm: AppViewModel,
    val ref: ChatRef,
    /** What is in the input field now (read when it is needed, not at every letter: the chat screen does not compose again for a letter), and how to put text there (a dictation does that). */
    val text: () -> String,
    val setText: (String) -> Unit,
    val online: Boolean,
    val canWrite: Boolean,
    /** The instance is working (the assistant is answering). */
    val working: Boolean,
)

/** What a guard says about a text that is about to be sent. */
sealed interface GuardVerdict {
    /** Send as it is. */
    data object Allow : GuardVerdict

    /** Do not send; the text stays in the field. [message] is shown to the user (already in the language of the app). */
    class Block(val message: String) : GuardVerdict
}

object ChatSlots {
    /**
     * Vault package: looks at every text before it leaves the phone (typed, queued, resent after a lost connection). May ask the user through
     * [ConfirmAsk] and answer Block. Default: everything goes.
     */
    @Volatile var sendGuard: suspend (ref: ChatRef, text: String, ask: ConfirmAsk) -> GuardVerdict = { _, _, _ -> GuardVerdict.Allow }

    /** Start package: true if [StartDialogSlot] takes over the restart of a session (then the chat opens it instead of restarting at once). */
    @Volatile var startDialogEnabled: Boolean = true
}

/** Asks the user a yes/no question in a dialog of the chat; resumes with the answer. */
fun interface ConfirmAsk {
    suspend fun ask(title: String, text: String, yes: String, no: String): Boolean
}

/** Voice package: extra button(s) in the line of the input field, left of the round action button (microphone, play). Empty until C fills it. */
@Composable
fun RowScope.ChatComposerExtraSlot(c: ChatSlotContext) { ScheduleButton(c) } // 0.9.2 C: W9, plan for later

/** Voice package: a panel above the input line (auto mode panel, reading controls). Empty until C fills it. */
@Composable
fun ChatPanelSlot(c: ChatSlotContext) { ActivityPanel(c) } // 0.9.2 C: W1, what the agent does right now

/** Dialogs of any package that belong to the chat (settings of the voice, vault prompts). Empty until a package fills it. */
@Composable
fun ChatDialogsSlot(c: ChatSlotContext) {}

/** Start package: the dialog for starting a session anew (bypass, code mode). Called always; shows only while [open]. */
@Composable
fun StartDialogSlot(vm: AppViewModel, ref: ChatRef, open: Boolean, onClose: () -> Unit) = RestartStartDialog(vm, ref, open, onClose)

/** For the voice package: what "Help" says by voice in auto mode; the same text as the help of the chat's menu. */
fun voiceHelpText(ctx: android.content.Context): String = ctx.getString(io.harnesscontrol.app.R.string.e_help_text)
