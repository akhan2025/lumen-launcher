package app.lumen.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.lumen.tv.data.Artwork

/**
 * Keep every installed app's original colors and full banner artwork. An
 * icon-only app uses its real icon against neutral deep glass; no logos
 * are manufactured or recolored. FocusTile draws the accent separately.
 */
@Composable
internal fun BoxScope.AppTileArt(artwork: Artwork?, label: String, showLabel: Boolean = true) {
    val surface = remember {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = .065f), Color.Black.copy(alpha = .12f)))
    }
    Box(Modifier.fillMaxSize().background(surface).clearAndSetSemantics {}) {
        if (artwork == null) {
            Text(label, Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
                color = Color.White, style = MaterialTheme.typography.titleMedium,
                fontSize = 14.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else if (!artwork.isIcon) {
            Image(
                remember(artwork.bitmap) { artwork.bitmap.asImageBitmap() }, null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else if (!showLabel) {
            Image(
                remember(artwork.bitmap) { artwork.bitmap.asImageBitmap() }, null,
                Modifier.align(Alignment.Center).fillMaxHeight(.72f).aspectRatio(1f),
                contentScale = ContentScale.Fit,
            )
        } else {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 7.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    remember(artwork.bitmap) { artwork.bitmap.asImageBitmap() }, null,
                    Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.height(4.dp))
                Text(label, Modifier.fillMaxWidth(), color = Color(0xFFF6F5F3),
                    style = MaterialTheme.typography.titleMedium, fontSize = 13.sp, lineHeight = 16.sp,
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
