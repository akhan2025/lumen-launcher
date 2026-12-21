package app.lumen.tv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

internal data class PanelOption(val key: String, val label: String, val select: () -> Unit)

@Composable
internal fun ModalPanel(title: String, detail: String?, options: List<PanelOption>, close: () -> Unit) {
    Dialog(onDismissRequest = close) {
        val first = remember { FocusRequester() }
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().heightIn(max = 410.dp)
            .glassPanel(shape)
            .padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.headlineLarge, fontSize = 26.sp,
                lineHeight = 32.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, Modifier.padding(top = 8.dp), color = Muted,
                style = MaterialTheme.typography.titleMedium, fontSize = 15.sp, lineHeight = 21.sp)
            LazyColumn(contentPadding = PaddingValues(horizontal = 9.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                itemsIndexed(options, key = { _, option -> option.key }) { index, option ->
                    FocusTile(option.label, Modifier.fillMaxWidth().height(42.dp).then(if (index == 0) Modifier.focusRequester(first) else Modifier),
                        onClick = option.select, onFocus = {}, radius = 9.dp) {
                        Text(option.label, Modifier.align(Alignment.CenterStart).padding(horizontal = 14.dp), color = Color.White,
                            style = MaterialTheme.typography.titleMedium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        LaunchedEffect(options.firstOrNull()?.key) { first.requestFocus() }
    }
}
