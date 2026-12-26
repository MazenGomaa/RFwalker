package com.rfwalker.core.wifi

import com.rfwalker.core.model.P2pPeer

/**
 * Display labels for Wi-Fi Direct values. Device types follow the Wi-Fi Simple Configuration "Primary Device Type"
 * attribute, which Android formats as "category-OUI-subcategory" (decimal-hex-decimal). Subcategories are only
 * standard under the Wi-Fi Alliance OUI 0050F204; any other OUI is the vendor's own and is labelled so.
 */
object P2pLabels {
    private const val WFA_OUI = "0050F204"

    private val categories = mapOf(
        1 to "Computer", 2 to "Input device", 3 to "Printer", 4 to "Camera", 5 to "Storage",
        6 to "Network infrastructure", 7 to "Display", 8 to "Multimedia", 9 to "Gaming", 10 to "Phone",
        11 to "Audio", 12 to "Docking", 255 to "Other",
    )

    private val subcategories: Map<Int, Map<Int, String>> = mapOf(
        1 to mapOf(1 to "PC", 2 to "server", 3 to "media center", 4 to "ultra-mobile PC", 5 to "notebook",
            6 to "desktop", 7 to "mobile internet device", 8 to "netbook", 9 to "tablet", 10 to "ultrabook"),
        2 to mapOf(1 to "keyboard", 2 to "mouse", 3 to "joystick", 4 to "trackball", 5 to "game controller",
            6 to "remote", 7 to "touchscreen", 8 to "biometric reader", 9 to "barcode reader"),
        3 to mapOf(1 to "printer", 2 to "scanner", 3 to "fax", 4 to "copier", 5 to "all-in-one"),
        4 to mapOf(1 to "still camera", 2 to "video camera", 3 to "webcam", 4 to "security camera"),
        5 to mapOf(1 to "NAS"),
        6 to mapOf(1 to "access point", 2 to "router", 3 to "switch", 4 to "gateway", 5 to "bridge"),
        7 to mapOf(1 to "TV", 2 to "picture frame", 3 to "projector", 4 to "monitor"),
        8 to mapOf(1 to "digital audio recorder", 2 to "video recorder", 3 to "media center extender",
            4 to "set-top box", 5 to "media server", 6 to "portable video player"),
        9 to mapOf(1 to "Xbox", 2 to "Xbox 360", 3 to "PlayStation", 4 to "game console", 5 to "portable game device"),
        10 to mapOf(1 to "Windows Mobile", 2 to "single-mode phone", 3 to "dual-mode phone",
            4 to "single-mode smartphone", 5 to "dual-mode smartphone"),
        11 to mapOf(1 to "tuner/receiver", 2 to "speakers", 3 to "music player", 4 to "headset",
            5 to "headphones", 6 to "microphone", 7 to "home theater"),
        12 to mapOf(1 to "computer dock", 2 to "media kiosk"),
    )

    /** "Phone (dual-mode smartphone)"; null when the peer gave none; "unknown (raw)" when it cannot be read. */
    fun deviceType(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split('-')
        val cat = parts.getOrNull(0)?.toIntOrNull()
        val oui = parts.getOrNull(1)
        val sub = parts.getOrNull(2)?.toIntOrNull()
        val catName = cat?.let { categories[it] }
        if (parts.size != 3 || catName == null || oui == null || sub == null) return "unknown ($raw)"
        if (!oui.equals(WFA_OUI, ignoreCase = true)) return "$catName (vendor subtype)"
        return "$catName (${subcategories[cat]?.get(sub) ?: "subtype $sub"})"
    }

    fun status(code: Int): String = when (code) {
        0 -> "connected"; 1 -> "invited"; 2 -> "failed"; 3 -> "available"; 4 -> "unavailable"
        else -> "status $code"
    }

    fun wfdDeviceType(code: Int): String = when (code) {
        0 -> "source"; 1 -> "primary sink"; 2 -> "secondary sink"; 3 -> "source or primary sink"
        else -> "type $code"
    }

    fun wpsMethods(pbc: Boolean, keypad: Boolean, display: Boolean): String =
        listOfNotNull("push button".takeIf { pbc }, "keypad".takeIf { keypad }, "display".takeIf { display })
            .joinToString(" · ").ifEmpty { "none" }
}

/**
 * A peer with when it was first and last in the platform's peer list (elapsed realtime ns, and wall clock).
 * [gone]: the newest list no longer has it, so its status is old.
 */
data class P2pSeen(
    val peer: P2pPeer, val firstSeenNs: Long, val lastSeenNs: Long, val lastSeenWallMs: Long, val gone: Boolean,
)

/**
 * Every peer seen during this discovery, by MAC. A peer that drops out of the platform's list stays, with its old
 * last-seen time and marked gone, so a device that answers only now and then is not lost. Newest first.
 */
class P2pPeerTable {
    private val byMac = LinkedHashMap<String, P2pSeen>()

    fun update(peers: List<P2pPeer>, elapsedNs: Long, wallMs: Long) {
        byMac.replaceAll { _, seen -> seen.copy(gone = true) }
        for (p in peers) {
            val old = byMac[p.mac]
            byMac[p.mac] = P2pSeen(p, old?.firstSeenNs ?: elapsedNs, elapsedNs, wallMs, gone = false)
        }
    }

    fun entries(): List<P2pSeen> = byMac.values.sortedWith(compareByDescending<P2pSeen> { it.lastSeenNs }.thenBy { it.peer.mac })

    fun clear() = byMac.clear()
}
