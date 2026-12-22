package app.lumen.tv.ui

/** Recover by stable option identity before falling back to the selected or first choice. */
internal fun panelFocusIndex(keys: List<String>, selectedIndex: Int, rememberedKey: String?): Int {
    val rememberedIndex = rememberedKey?.let(keys::indexOf) ?: -1
    return when {
        rememberedIndex >= 0 -> rememberedIndex
        selectedIndex in keys.indices -> selectedIndex
        keys.isNotEmpty() -> 0
        else -> -1
    }
}
