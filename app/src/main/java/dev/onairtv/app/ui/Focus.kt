package dev.onairtv.app.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** Focuses [target], or whatever is nearest in [direction] when it's scrolled out of sight. */
internal fun FocusManager.moveTo(target: FocusRequester, direction: FocusDirection) {
    runCatching { target.requestFocus() }.onFailure { moveFocus(direction) }
}

/** Keeps ▲/▼ inside a column: at its ends they do nothing, rather than jump to a neighbour. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.keepsVerticalFocus(): Modifier = focusProperties {
    exit = {
        if (it == FocusDirection.Up || it == FocusDirection.Down) FocusRequester.Cancel
        else FocusRequester.Default
    }
}.focusGroup()

/** Runs [action] for a press of [key], but not while it's held down, and swallows the key. */
internal fun Modifier.onKeyPress(key: Key, action: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (event.key != key) return@onPreviewKeyEvent false
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) action()
    true
}

/**
 * Handles Back for whatever has focus in here. A BackHandler isn't enough: with a row focused,
 * Compose spends Back on moving focus out of it, and the back dispatcher never sees it.
 *
 * Acts on key-up, and only when the press began here too, so the press that closed the keyboard or
 * another screen isn't taken for a second one. That goes for its key repeats too: held a little long,
 * a press can still be going when focus arrives here.
 */
@Composable
internal fun Modifier.onBackKey(action: () -> Unit): Modifier {
    var pressed by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { event ->
        if (event.key != Key.Back) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) {
            if (event.nativeKeyEvent.repeatCount == 0) pressed = true
        } else if (pressed) {
            pressed = false
            action()
        }
        true
    }
}
