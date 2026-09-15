package dev.vayou.core.ui.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import dev.vayou.core.ui.R
import dev.vayou.core.ui.designsystem.MediaListLayoutDefaults
import dev.vayou.core.ui.theme.VayouTheme

/**
 * A folder, sized by [width]; the height follows the folder's own proportions.
 *
 * An open folder: the panel behind, a sheet of paper in it, and the front leaning away. The front
 * is wider at the foot than at the mouth, which is what says it is open rather than a flat card.
 *
 * [folderColor] is the folder behind, and the front is a lighter face of the same card. What shows
 * between them is that panel on its own, which is what says the folder is open.
 *
 * No sheet of paper in the gap. At the size a row draws this it came out a hairline, and a white
 * line between two amber panels does not say "there is paper in here" — it says the two pieces have
 * failed to meet. In a dark theme it was the brightest thing in the drawing as well.
 *
 * No symbol on it. What a folder holds is already said by the tab it was opened from and by the rows
 * underneath, and a glyph there only competed with them.
 *
 * Amber, because that is what colour is for here. A folder sits interleaved with covers and
 * thumbnails, all of which carry their own colour; a grey shape among them reads as an image that
 * failed to load.
 */
@Composable
fun VayouFolderGraphic(modifier: Modifier = Modifier, folderColor: Color = VayouTheme.colors.accentFixed) {
    // The caller sets the width -- `Modifier.width(x)` where the size is known, `fillMaxWidth()` in
    // a grid cell whose width the grid decides. Taken as a Dp instead, a cell that measures itself
    // could not say what it wanted, which is what left the grid counting columns.
    Box(modifier = modifier) {
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.folder_thumb),
            contentDescription = null,
            tint = folderColor,
            modifier = Modifier.fillMaxWidth().aspectRatio(FolderAspectRatio),
        )
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.folder_thumb_front),
            contentDescription = null,
            tint = VayouTheme.colors.folderFrontColor,
            modifier = Modifier.fillMaxWidth().aspectRatio(FolderAspectRatio),
        )
    }
}

/** The drawing's own bounds, not the square an icon usually ships in. The margin around the shape
 *  would otherwise be measured by the row as part of the folder, and turn into a gap the other
 *  libraries do not have. */
private const val FolderAspectRatio = 367.602f / 279.825f

/**
 * The folder drawing on the grey tile a leading square is.
 *
 * A sheet's leading slot is a filled square everywhere else in the app -- a cover, a thumbnail, a
 * glyph on grey -- so a bare drawing floating in it read as a different kind of object from the
 * rows behind it. The two folder sheets disagreed about this in opposite directions: the network
 * one had the tile and drew a hollow glyph on it, the music one drew the folder and dropped the
 * tile. This is both halves: the tile, and the folder that is actually a folder.
 */
@Composable
fun VayouFolderTile(modifier: Modifier = Modifier, size: Dp = MediaListLayoutDefaults.LeadingSize) {
    Box(
        modifier = modifier
            .size(size)
            .clip(VayouTheme.shapes.medium)
            .background(VayouTheme.colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        VayouFolderGraphic(modifier = Modifier.width(size * FolderShare))
    }
}

/** As wide inside its tile as a glyph is: the same weight of mark, so a row of them keeps a rhythm. */
private const val FolderShare = 0.56f
