@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.HomeActions
import app.lumen.tv.data.Artwork
import app.lumen.tv.domain.WatchNextItem
import app.lumen.tv.domain.artworkKey
import app.lumen.tv.domain.playbackPresentation

/**
 * Real provider metadata only. The detail surface shares the bounded artwork
 * loader and playback rules used by Home; it never searches for art. The
 * caller dismisses on Resume before dispatching the provider launch, so Home
 * owns focus restoration.
 */
@Composable
internal fun ProgramDetailsPanel(
    program: WatchNextItem,
    actions: HomeActions,
    allowOnlineArtwork: Boolean,
    onResume: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val imageKey = program.artworkKey()
        var artwork by remember(imageKey, actions, allowOnlineArtwork) { mutableStateOf<Artwork?>(null) }
        LaunchedEffect(imageKey, actions, allowOnlineArtwork) {
            artwork = actions.programArtwork(program, allowOnlineArtwork)
        }
        val playback = program.playbackPresentation()
        val resumeRequester = remember(program.id) { FocusRequester() }
        var initialFocusComplete by remember(program.id) { mutableStateOf(false) }
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val compact = maxWidth < 740.dp || maxHeight < 420.dp
            val padding = if (compact) 16.dp else 22.dp
            val panelWidth = (maxWidth * .90f).coerceAtMost(800.dp)
            val contentHeight = (maxHeight * .61f).coerceIn(156.dp, 264.dp)
            val artShape = RoundedCornerShape(12.dp)
            val artBase = remember {
                Brush.linearGradient(listOf(Color(0xFF263749), Color(0xFF111D2B)))
            }

            Row(
                Modifier.width(panelWidth).glassPanel(RoundedCornerShape(20.dp)).padding(padding),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The same rectangular slot is retained while the provider
                // request resolves, succeeds or fails. Portrait posters and
                // landscape thumbnails both fit without cropping or stretching.
                Box(
                    Modifier.weight(.43f).height(contentHeight).clip(artShape).background(artBase),
                    contentAlignment = Alignment.Center,
                ) {
                    val image = artwork
                    if (image != null) {
                        Image(remember(image.bitmap) { image.bitmap.asImageBitmap() }, null,
                            Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else {
                        // No invented thumbnail or poster; a simple text surface
                        // is useful both during loading and when art is unavailable.
                        Text(program.title, Modifier.padding(14.dp), color = Color.White.copy(alpha = .88f),
                            fontSize = if (compact) 17.sp else 20.sp, fontWeight = FontWeight.Medium,
                            lineHeight = if (compact) 21.sp else 25.sp, textAlign = TextAlign.Center,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }

                Column(Modifier.weight(.57f).height(contentHeight)) {
                    Text(program.title, color = Color(0xFFF6F5F2),
                        style = MaterialTheme.typography.headlineLarge,
                        fontSize = if (compact) 24.sp else 32.sp,
                        lineHeight = if (compact) 28.sp else 38.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val subtitle = program.subtitle?.takeIf(String::isNotBlank)
                    if (subtitle != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(subtitle, color = Muted, fontSize = if (compact) 13.sp else 16.sp,
                            lineHeight = if (compact) 17.sp else 20.sp,
                            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.weight(1f))
                    if (playback != null) {
                        ProgramPlaybackTrack(playback, Modifier.fillMaxWidth())
                        playback.remainingMinutes?.let { remaining ->
                            Spacer(Modifier.height(5.dp))
                            Text("$remaining min left", color = Muted,
                                fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        FocusTile("Resume", Modifier.weight(1f).height(if (compact) 38.dp else 44.dp)
                            .focusRequester(resumeRequester),
                            onClick = onResume, onFocus = { initialFocusComplete = true },
                            radius = 9.dp, accent = Color(0xFFE5CA9E), containerColor = Color(0xFF41404A)) {
                            Text("Resume", Modifier.align(Alignment.Center),
                                color = Color.White, fontSize = if (compact) 14.sp else 16.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        FocusTile("Close", Modifier.weight(1f).height(if (compact) 38.dp else 44.dp),
                            onClick = onClose, onFocus = { initialFocusComplete = true }, radius = 9.dp) {
                            Text("Close", Modifier.align(Alignment.Center),
                                color = Color.White, fontSize = if (compact) 14.sp else 16.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        LaunchedEffect(program.id, windowFocused) {
            // Wait for the dialog's focus tree to attach. Never pull focus
            // back after the viewer has moved to Close.
            if (!windowFocused || initialFocusComplete) return@LaunchedEffect
            repeat(4) {
                withFrameNanos { }
                if (initialFocusComplete) return@LaunchedEffect
                try {
                    resumeRequester.requestFocus()
                } catch (_: IllegalStateException) {
                    // Focus target not attached yet.
                }
            }
        }
    }
}
