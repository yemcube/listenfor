package listenfor.v51

internal enum class Tier { HeadsUp, Alert }

internal class DoorEvents(windowSeconds: Int) {
    private val window = windowSeconds * 16000L
    private var last = -32000L
    private var pending: Long? = null
    private var full = false

    fun cross(end: Long, hard: Boolean): Tier? {
        val fresh = end - last >= 32000L
        last = end
        if (fresh) full = false
        if (full) return null
        if (hard || (fresh && pending?.let { end - it <= window } == true)) {
            full = true
            pending = null
            return Tier.Alert
        }
        if (fresh) {
            pending = end
            return Tier.HeadsUp
        }
        return null
    }
}

