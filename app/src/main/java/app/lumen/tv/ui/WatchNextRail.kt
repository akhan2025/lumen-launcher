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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
    onDetails: ((WatchNextItem) -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
        RailHeading("Up Next", margin)
        if (onDetails != null) {
            Spacer(Modifier.weight(1f))
            Text("Hold OK for details", Modifier.padding(end = margin),
                color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    LazyRow(state = list, modifier = Modifier.fillMaxWidth().focusGroup(),
        contentPadding = PaddingValues(horizontal = margin, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
        items(programs, key = { it.id }) { program ->
            val target = FocusTarget.Program(program.id)
            val imageKey = program.artworkKey()
            var artwork by remember(imageKey, actions, allowOnlineArtwork) { mutableStateOf<Artwork?>(null) }
            LaunchedEffect(imageKey, actions, allowOnlineArtwork) { artwork = actions.programArtwork(program, allowOnlineArtwork) }
            val playback = program.playbackPresentation()
            val progressDescription = listOfNotNull(
                program.subtitle?.takeIf(String::isNotBlank),
                playback?.remainingMinutes?.let { "$it min left" },
            ).joinToString(". ")
            Column(Modifier.width(width)) {
                FocusTile(program.title, Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(anchor(target))
                    .then(if (progressDescription.isNotEmpty()) Modifier.semantics { stateDescription = progressDescription } else Modifier),
                    onClick = { actions.launchProgram(program) }, onFocus = { focus(target) },
                    onLongClick = onDetails?.let { details -> { details(program) } },
                    radius = GalleryCardRadius,
                    containerColor = Color.Transparent, idleBorderAlpha = .08f) {
                    val image = artwork
                    if (image != null) TileArt(image, program.title)
                    else ProgramTitleCard(program.title)
                }
                ProgramCaption(program, playback)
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
private fun ProgramCaption(program: WatchNextItem, playback: ProgramPlayback?) {
    Column(Modifier.fillMaxWidth().height(49.dp).padding(start = 2.dp, end = 2.dp, top = 4.dp)) {
        ProgramPlaybackTrack(playback, Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                program.title,
                modifier = Modifier.weight(1f),
                color = Color(0xFFF1F3F7),
                style = MaterialTheme.typography.titleMedium,
                fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (playback?.remainingMinutes != null) {
                Spacer(Modifier.width(5.dp))
                Text("${playback.remainingMinutes} min left",
                    color = Color.White.copy(alpha = .69f), fontSize = 11.sp,
                    maxLines = 1)
            }
        }
        // Fixed secondary band even when the provider omits a subtitle.
        program.subtitle?.takeIf(String::isNotBlank)?.let { subtitle ->
            Text(subtitle, Modifier.fillMaxWidth().height(16.dp),
                color = Muted, fontSize = 12.sp, lineHeight = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        } ?: Spacer(Modifier.height(16.dp))
    }
}

/** Unknown playback still occupies the same reserved height without an invented meter. */
@Composable
internal fun ProgramPlaybackTrack(playback: ProgramPlayback?, modifier: Modifier = Modifier) {
    if (playback == null) {
        Spacer(modifier.height(3.dp))
    } else {
        val lineShape = remember { RoundedCornerShape(2.dp) }
        Box(modifier.height(3.dp).background(Color.White.copy(alpha = .19f), lineShape)) {
            if (playback.fraction > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(playback.fraction)
                .background(Color(0xFFE5CA9E), lineShape))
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
