package com.rfwalker.core.cellular

/**
 * Dialer code that opens the phone maker's own signal screen, used only to compare readings by eye.
 * Only Samsung is known (`*#0011#`, "ServiceMode"); every other maker returns null and the UI hides the button.
 * The app only opens the dialer with the code. It never reads the service menu.
 */
object ServiceMenu {
    fun codeFor(manufacturer: String?): String? =
        if (manufacturer?.trim().equals("samsung", ignoreCase = true)) "*#0011#" else null

    /**
     * `tel:` URI for the dialer. `#` must be percent-encoded or the URI parser drops it as a fragment.
     * The closing `#` is left off: the S24 dialer runs the code only when that key is typed, so the user taps it once.
     */
    fun dialUri(code: String): String = "tel:" + code.removeSuffix("#").replace("#", "%23")
}
