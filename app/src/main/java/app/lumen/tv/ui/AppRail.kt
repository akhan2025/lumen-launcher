@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumen.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
internal fun AppRail(
    apps: List<AppTile>, actions: HomeActions, list: LazyListState,
    width: Dp, margin: Dp, gap: Dp, anchor: (FocusTarget) -> Modifier,
    focus: (FocusTarget) -> Unit, menu: (AppTile) -> Unit, allApps: () -> Unit,
    collection: HomeCollectionShelf? = null,
) {
    RailHeading(collection?.name ?: "Favorites", margin)
    LazyRow(
        state = list,
        modifier = Modifier.fillMaxWidth().focusGroup(),
        contentPadding = PaddingValues(horizontal = margin, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        items(apps, key = { "app:${it.id}" }) { app ->
            val target = collection?.let { FocusTarget.CollectionApp(it.id, app.id) } ?: FocusTarget.App(app.id)
            val description = collection?.let { "${app.label} in ${it.name}" } ?: app.label
            var artwork by remember(app, actions) { mutableStateOf<Artwork?>(null) }
            LaunchedEffect(app, actions) { artwork = actions.appArtwork(app) }
            FocusTile(description, Modifier.width(width).aspectRatio(16f / 9f).then(anchor(target)),
                onClick = { actions.launchApp(app) }, onLongClick = { menu(app) }, onFocus = { focus(target) },
                radius = GalleryCardRadius,
                containerColor = Color(0x352B3947),
                idleBorderAlpha = if (artwork?.isIcon == false) .08f else .22f,
                accent = artwork?.focusAccentArgb?.let { Color(it) }) {
                AppTileArt(artwork, app.label)
            }
        }
        item(key = "all-apps") {
            val target = collection?.let { FocusTarget.CollectionOpen(it.id) } ?: FocusTarget.AllApps
            val description = collection?.let { "Open collection: ${it.name}" } ?: "All apps"
            FocusTile(description, Modifier.width(width).aspectRatio(16f / 9f).then(anchor(target)),
                onClick = allApps, onFocus = { focus(target) }, radius = GalleryCardRadius,
                containerColor = Color(0x162B3947), idleBorderAlpha = .34f) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(20.dp)) {
                        val unit = size.width / 2.4f
                        val space = size.width - unit
                        for (x in 0..1) for (y in 0..1) {
                            drawRoundRect(Color(0xFFE1E7EF), Offset(x * space, y * space),
                                Size(unit, unit), CornerRadius(3.dp.toPx()))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(if (collection == null) "All apps" else "Open collection",
                        color = Color.White, style = MaterialTheme.typography.titleMedium,
                        fontSize = if (collection == null) 14.sp else 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

internal val GalleryCardRadius = 10.dp

@Composable
internal fun RailHeading(title: String, margin: Dp) {
    Text(title, Modifier.padding(start = margin).height(24.dp),
        color = Color(0xFFF1F4F7), style = MaterialTheme.typography.titleMedium,
        fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun TileCaption(text: String) {
    Text(text, Modifier.fillMaxWidth().height(24.dp).padding(top = 4.dp, start = 2.dp),
        color = Color(0xFFF1F3F7),
        style = MaterialTheme.typography.titleMedium, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun BoxScope.TileArt(artwork: Artwork?, fallback: String) {
    if (artwork == null) {
        Text(fallback, Modifier.align(Alignment.Center).padding(horizontal = 10.dp), color = Color.White,
            style = MaterialTheme.typography.titleMedium, fontSize = 16.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
    } else {
        Box(Modifier.fillMaxSize().background(artwork.tintArgb?.let { Color(it) } ?: Color.Transparent))
        Image(remember(artwork.bitmap) { artwork.bitmap.asImageBitmap() }, null,
            if (artwork.isIcon) Modifier.align(Alignment.Center).fillMaxHeight(.64f).aspectRatio(1f) else Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit)
    }
}
