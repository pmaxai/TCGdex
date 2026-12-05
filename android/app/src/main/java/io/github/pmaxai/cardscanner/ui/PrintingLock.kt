package io.github.pmaxai.cardscanner.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.pmaxai.cardscanner.data.Printing

/**
 * Held for a second: [onHold] (null: nothing). Watches the touch before the button under it
 * does, and takes the rest of a hold for itself, so the button's own tap doesn't follow; a
 * swipe (a scrolling row of chips) or a quick tap is left alone. [haptic]: a short vibration
 * (not in YouTube Mode, where it would shake the tripod).
 */
fun Modifier.holdForASecond(haptic: Boolean = true, onHold: (() -> Unit)?): Modifier = if (onHold == null) this else composed {
    val hold by rememberUpdatedState(onHold)
    val feedback = LocalHapticFeedback.current
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // released, or moved away (a swipe), before the second is up: not a hold
            val ended = withTimeoutOrNull(1000L) {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (ended == null) {
                if (haptic) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                hold()
                // the rest of this touch belongs to the hold: no tap afterwards
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
            }
        }
    }
}

/** A printing to pick (tap: this card) or to keep for the next cards (held for a second: the repeat symbol). */
@Composable
fun PrintingChip(text: String, selected: Boolean, repeats: Boolean, onHold: () -> Unit, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick,
        label = { Text(text, fontSize = 12.sp, maxLines = 1) },
        leadingIcon = if (repeats) { { Icon(AppIcons.Repeat, "kept for the next cards", Modifier.size(16.dp)) } } else null,
        modifier = Modifier.holdForASecond(onHold = onHold)
            .then(if (repeats) Modifier.border(2.dp, Gold, RoundedCornerShape(8.dp)) else Modifier))
}

/** Under the printings while one is locked: what happens to the next cards. */
@Composable
fun PrintingLockNote(kind: Printing.Kind, has: Boolean) {
    val color = if (has) Gold else Warn
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Icon(AppIcons.Repeat, null, Modifier.size(14.dp), tint = color)
        Text(if (has) " ${kind.label} kept for the next cards · hold it again to stop"
             else " ${kind.label} kept for the next cards – this card has no ${kind.label.lowercase()}",
            color = color, fontSize = 12.sp)
    }
}
