package app.lumen.tv.domain

/** An explicit remote hide takes precedence over late first-frame or window
 * activation events. An ordinary timeout, however, can be revealed when a
 * slow first artwork finally arrives. No clock or Android state is needed. */
internal data class AmbientChromeVisibility(
    val visible: Boolean = true,
    private val manuallyHidden: Boolean = false,
) {
    fun toggle(): AmbientChromeVisibility =
        if (visible) AmbientChromeVisibility(false, true) else AmbientChromeVisibility()

    fun revealAutomatically(): AmbientChromeVisibility =
        if (manuallyHidden) this else AmbientChromeVisibility()

    fun revealFromInput(): AmbientChromeVisibility = AmbientChromeVisibility()

    fun timeout(): AmbientChromeVisibility = copy(visible = false)
}
