package dev.vayou.core.ui.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.vayou.core.ui.designsystem.MediaListLayoutDefaults
import dev.vayou.core.ui.theme.VayouTheme

/**
 * The row under a section's title that picks how its library is sliced.
 *
 * Words, and an outlined capsule round the chosen one: a thin line in the ink colour, with nothing
 * filled behind it, so the word reads as picked without becoming a button. Every label carries the
 * same capsule and padding -- only the chosen one draws its line -- so the row keeps its widths and
 * nothing slides along it as the choice moves. The first outline starts at the margin the list below
 * keeps: pulled further left, to put the word on that margin, it sat against the screen's edge.
 *
 * A press is answered in ink rather than behind it. Held down, an unchosen label takes the colour a
 * chosen one has -- the change the press is about to make, shown a moment early -- where a patch of
 * grey flashing behind the word would be a second thing happening over the same event.
 *
 * Scrolls sideways so the set can grow past the screen without wrapping -- a second row costs more
 * height than the list below it can spare. Selection is by index because every caller drives it from
 * an enum's entries.
 */
@Composable
fun VayouTabRow(labels: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = HorizontalMargin, vertical = RowPadding),
        horizontalArrangement = Arrangement.spacedBy(Gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            // Eased rather than switched, so lifting off a label you decided against fades back
            // instead of blinking.
            val ink by animateColorAsState(
                targetValue = if (selected || pressed) {
                    VayouTheme.colors.onSurface
                } else {
                    VayouTheme.colors.onSurfaceVariant.copy(alpha = UnselectedInk)
                },
                animationSpec = tween(InkDurationMs),
                label = "tabInk",
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .border(
                        width = OutlineWidth,
                        color = if (selected) VayouTheme.colors.onSurface else Color.Transparent,
                        shape = CircleShape,
                    )
                    .clickable(
                        // The press is read from the source and drawn as ink above, so the ripple
                        // that would otherwise paint a patch behind the word is left off.
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = CapsulePaddingX, vertical = CapsulePaddingY),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    // One style for every label, chosen or not. Colour and the outline carry the
                    // difference; a word that thickens as it is chosen also widens, and the labels
                    // beside it would slide along the row on every press.
                    style = VayouTheme.typography.titleMedium,
                    color = ink,
                )
            }
        }
    }
}

/**
 * How much ink the ones not chosen keep.
 *
 * The variant role alone was still a heading: four of them side by side read as four things to do
 * rather than as one chosen and three waiting. Held back to two thirds they step behind the label
 * that matters without going so far that they look unavailable — they are still where you tap.
 */
private const val UnselectedInk = 0.65f

/** Short enough to belong to the press, long enough that the word does not blink. */
private const val InkDurationMs = 180

/** The margin the lists below start at, where the first capsule's outline starts. */
private val HorizontalMargin = MediaListLayoutDefaults.ScreenMargin

/** Above and below the row, so the capsules have the room the old rule under the words had. */
private val RowPadding = 4.dp

/** Thin enough to read as an outline, not a frame. */
private val OutlineWidth = 1.5.dp

/** Room inside the capsule: the sides wide enough that the word does not touch the curve, and the
 *  top and bottom making a line of text a target a thumb can find. */
private val CapsulePaddingX = 12.dp

private val CapsulePaddingY = 8.dp

/** None: the capsules' own padding already keeps the words apart, 24 dp from one word to the next. */
private val Gap = 0.dp
