package com.kamaje122.kmpeople.maps

import android.net.Uri

/** 今天路線：幾站排成一條。 */
object Route {
    /** 自動排順序時最多幾站；再多，免費金鑰一天的次數很快用完 */
    const val MAX_AUTO = 6

    /** 從出發地開始，每次去最近的那一站。@return 順序，和每一段的車程 */
    fun <T> nearest(from: T, stops: List<T>, way: (T, T) -> MapsMcp.Way): Pair<List<T>, List<MapsMcp.Way>> {
        val left = stops.toMutableList(); val order = ArrayList<T>(); val legs = ArrayList<MapsMcp.Way>(); var at = from
        while (left.isNotEmpty()) { val (next, w) = left.map { it to way(at, it) }.minBy { it.second.seconds }; left -= next; order += next; legs += w; at = next }
        return order to legs
    }
    /** 自動排會查幾次 */
    fun asks(n: Int) = n * (n + 1) / 2

    fun link(from: String, stops: List<String>, mode: TravelMode): String {
        fun e(s: String) = Uri.encode(s.lines().joinToString(" ").trim())
        return "https://www.google.com/maps/dir/?api=1" + (if (from.isBlank() || from == GoogleMaps.HERE) "" else "&origin=${e(from)}") + "&destination=${e(stops.last())}" +
            (if (stops.size > 1) "&waypoints=" + stops.dropLast(1).joinToString("%7C") { e(it) } else "") + "&travelmode=" + when (mode) { TravelMode.WALK -> "walking"; TravelMode.TRANSIT -> "transit"; TravelMode.SCOOTER -> "two-wheeler"; else -> "driving" }
    }
}
