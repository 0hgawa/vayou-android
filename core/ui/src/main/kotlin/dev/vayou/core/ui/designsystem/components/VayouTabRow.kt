package dev.vayou.core.ui.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.vayou.core.ui.designsystem.MediaListLayoutDefaults
import dev.vayou.core.ui.theme.VayouTheme

/**
 * The row under a section's title that picks how its library is sliced.
 *
 * Words, and a short rule under the chosen one. Nothing carries a filled shape: a pill behind the
 * chosen word was a second mark for the same thing, and its own padding pushed the first word off
 * the margin the list below keeps. The first label now begins exactly where the rows beneath it
 * begin, so the column has one left edge from the title down to the last row.
 *
 * The rule is a short dash rather than a line the width of the label — twenty dp, centred, with its
 * ends rounded off. A rule that matches the word changes length with every word and turns the row
 * into a set of underlined links; one that is always the same length is a marker, and the eye reads
 * it as position rather than as decoration.
 *
 * A press is answered in ink rather than behind it. Held down, an unchosen label takes the colour a
 * chosen one has — the change the press is about to make, shown a moment early — where a patch of
 * grey flashing behind the word would be a second thing happening over the same event.
 *
 * One style for every label. What the chosen one has is the ink and the rule under it -- the same
 * two things the references use, and neither of them changes how wide the word is.
 *
 * Scrolls sideways so the set can grow past the screen without wrapping — a second row costs more
 * height than the list below it can spare. Selection is by index because every caller drives it from
 * an enum's entries.
 */
@Composable
fun VayouTabRow(labels: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = HorizontalMargin),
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
            Column(
                modifier = Modifier
                    .clickable(
                        // The press is read from the source and drawn as ink above, so the ripple
                        // that would otherwise paint a patch behind the word is left off.
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { onSelect(index) },
                    )
                    // Only vertical: padding on the sides would take the first word off the margin
                    // again. It is here to make a line of text a target a thumb can find.
                    .padding(vertical = TouchPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = label,
                    // One style for every label, chosen or not. Colour carries the difference on
                    // its own, and a word that thickens as it is chosen is a word that also widens:
                    // the labels beside it slide along the row to make the room, on every press.
                    style = VayouTheme.typography.titleMedium,
                    color = ink,
                )
                Spacer(modifier = Modifier.height(RuleGap))
                // Drawn for every label and coloured for one, so the row keeps its height and the
                // words do not step down as the choice moves along it.
                Box(
                    modifier = Modifier
                        .size(width = RuleWidth, height = RuleHeight)
                        .background(
                            color = if (selected) VayouTheme.colors.onSurface else Color.Transparent,
                            shape = CircleShape,
                        ),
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

/** The margin the lists below start at, so the first label stands over the first row. */
private val HorizontalMargin = MediaListLayoutDefaults.ScreenMargin

/** Above and below, which is what makes a line of text a target a thumb can find. */
private val TouchPadding = 10.dp

/** Clear of the descenders, close enough to belong to the word rather than to the row. */
private val RuleGap = 6.dp

/** The same short dash under every word, whatever the word is as wide as. */
private val RuleWidth = 20.dp

private val RuleHeight = 3.dp

/** Wide enough that two words read as two, now that neither has a shape to separate them. */
private val Gap = 16.dp
