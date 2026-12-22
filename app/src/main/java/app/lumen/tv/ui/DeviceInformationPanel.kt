package app.lumen.tv.ui

import android.app.ActivityManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlin.math.roundToInt

/** Data is read only while the panel is open. No identifiers or telemetry. */
@Composable
internal fun DeviceInformationPanel(close: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val snapshot = remember(context, view) {
        val manager = context.getSystemService(ActivityManager::class.java)
        val mode = view.display?.mode
        val display = mode?.let { "${it.physicalWidth} × ${it.physicalHeight} · ${it.refreshRate.roundToInt()} Hz" }
            ?: "Unavailable"
        val heap = manager?.let { "${it.memoryClass} MB · Low-RAM: ${if (it.isLowRamDevice) "Yes" else "No"}" }
            ?: "Unavailable"
        "Android API ${Build.VERSION.SDK_INT}\nDisplay mode: $display\nApp heap class: $heap"
    }
    ModalPanel("Device information", snapshot, listOf(PanelOption("back", "Back", close)), close, detailMaxLines = 6)
}
