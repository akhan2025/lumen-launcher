@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.HomeActions
import app.lumen.tv.data.Artwork
import app.lumen.tv.domain.*

@Composable
internal fun WatchNextRail(
    programs: List<WatchNextItem>, actions: HomeActions, list: LazyListState,
    width: Dp, margin: Dp, gap: Dp, anchor: (FocusTarget) -> Modifier, allowOnlineArtwork: Boolean, focus: (FocusTarget) -> Unit,
) {
    RailHeading("Up Next", margin)
    LazyRow(state = list, modifier = Modifier.fillMaxWidth().focusGroup(),
        contentPadding = PaddingValues(horizontal = margin, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
        items(programs, key = { it.id }) { program ->
            val target = FocusTarget.Program(program.id)
            val imageKey = program.artworkKey()
            var artwork by remember(imageKey, actions, allowOnlineArtwork) { mutableStateOf<Artwork?>(null) }
            LaunchedEffect(imageKey, actions, allowOnlineArtwork) { artwork = actions.programArtwork(program, allowOnlineArtwork) }
            Column(Modifier.width(width)) {
                FocusTile(program.title, Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(anchor(target)),
                    onClick = { actions.launchProgram(program) }, onFocus = { focus(target) },
                    radius = GalleryCardRadius,
                    containerColor = Color.Transparent, idleBorderAlpha = .08f) {
                    val image = artwork
                    if (image != null) TileArt(image, program.title)
                    else ProgramTitleCard(program.title)
                }
                ProgramCaption(program)
            }
        }
    }
}

/**
 * Artwork, playback position and caption occupy separate bands. Even
 * unknown-duration programs reserve the same caption geometry, and the
 * line never covers a face or logo. Position is provider data, not an
 * invented ranking or estimate.
 */
@Composable
private fun ProgramCaption(program: WatchNextItem) {
    Column(Modifier.fillMaxWidth().height(26.dp).padding(start = 2.dp, end = 2.dp, top = 3.dp)) {
        Text(
            program.title,
            modifier = Modifier.fillMaxWidth().height(20.dp),
            color = Color(0xFFF1F3F7),
            style = MaterialTheme.typography.titleMedium,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        if (program.durationMs > 0L && program.positionMs >= 0L) {
            val progress = (program.positionMs.toFloat() / program.durationMs).coerceIn(0f, 1f)
            val lineShape = remember { RoundedCornerShape(1.dp) }
            Box(
                Modifier.fillMaxWidth().height(2.dp)
                    .background(Color.White.copy(alpha = .18f), lineShape),
            ) {
                if (progress > 0f) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress)
                        .background(Color(0xFFE5CA9E), lineShape))
                }
            }
        } else {
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun ProgramTitleCard(title: String) {
    val brush = remember { Brush.linearGradient(listOf(Color(0xFF283B4B), Color(0xFF202B36), Color(0xFF151B24))) }
    Box(Modifier.fillMaxSize().background(brush).padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 18.sp, color = Color.White,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
