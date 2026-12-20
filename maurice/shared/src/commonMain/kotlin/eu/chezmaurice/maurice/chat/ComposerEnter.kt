package eu.chezmaurice.maurice.chat

import androidx.compose.ui.input.key.KeyEvent

/** What an Enter press does in the chat composer. */
internal enum class EnterAction {
    /** Not ours: the field does what it always does (an on-screen keyboard's line break). */
    Pass,
    /** Ours, and nothing happens: nothing to send, or Maurice is still answering. */
    Swallow,
    /** A line break typed at the caret. */
    NewLine,
    /** ➤: the draft goes to Maurice. */
    AskMaurice,
    /** The room's one send: to its people, and to Maurice when the draft calls him. */
    PostToRoom,
}

/**
 * Enter in the composer (16 November
 * 2026), as in every chat app on a computer:
 *
 * - a **hardware keyboard**'s Enter sends, and so does Ctrl-Enter; Shift- or
 *   Alt-Enter breaks the line. In a room what is sent goes to its people, and
 *   to Maurice too when the message calls him ([callsMaurice], `@maurice`):
 *   one button there, one meaning for the key (20 December 2026);
 * - an **on-screen keyboard**'s Enter keeps breaking the line: there, a
 *   message leaves by its button;
 * - while an input method is **composing** (Japanese, Chinese, a dead key),
 *   Enter confirms the composition and is never a send;
 * - with nothing to send, or Maurice still answering what is for him, it does nothing.
 *
 * Until then Enter broke the line everywhere and only Ctrl-Enter sent.
 */
internal fun enterAction(
    hardware: Boolean,
    composing: Boolean,
    ctrl: Boolean,
    shift: Boolean,
    alt: Boolean,
    room: Boolean,
    canSend: Boolean,
    canAskMaurice: Boolean,
    /** In a room: the draft names Maurice, and its author may ask him. */
    callsMaurice: Boolean = false,
): EnterAction {
    if (composing || !hardware) return EnterAction.Pass
    if (!ctrl && (shift || alt)) return EnterAction.NewLine
    return when {
        !canSend -> EnterAction.Swallow
        room -> if (callsMaurice && !canAskMaurice) EnterAction.Swallow else EnterAction.PostToRoom
        canAskMaurice -> EnterAction.AskMaurice
        else -> EnterAction.Swallow
    }
}

/** True when the key came from a physical keyboard, not from one drawn on the screen. */
internal expect fun KeyEvent.isFromHardwareKeyboard(): Boolean
