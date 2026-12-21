package app.lumen.tv.data

import android.content.Context
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import app.lumen.tv.domain.HdmiInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HdmiSource(context: Context) {
    private val context = context.applicationContext

    suspend fun load(): List<HdmiInput> = withContext(Dispatchers.IO) {
        try {
            val manager = context.getSystemService(TvInputManager::class.java)
                ?: return@withContext emptyList()
            hdmiInputs(manager.tvInputList.map { input ->
                TvInputCandidate(
                    id = input.id,
                    label = input.loadCustomLabel(context)?.toString()?.takeIf { it.isNotBlank() }
                        ?: input.loadLabel(context).toString().ifBlank { input.id },
                    parentId = input.parentId,
                    isHdmi = input.type == TvInputInfo.TYPE_HDMI,
                    isPassthrough = input.isPassthroughInput,
                )
            })
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}
