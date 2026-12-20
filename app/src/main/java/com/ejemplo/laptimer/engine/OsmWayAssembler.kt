package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.LatLon
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot

/** Filtra vies de servei/boxes d'Overpass i acobla el bucle principal del circuit amb tolerància ampliada. */
internal object OsmWayAssembler {

    private val PIT_NAME_REGEX = Regex(
        "\\bpit[\\s_-]*(lane|entry|exit|road)?\\b|\\bpitlane\\b|\\bboxes\\b",
        RegexOption.IGNORE_CASE
    )

    private data class WayCandidate(val points: List<LatLon>, val priority: Int)

    fun parse(jsonStr: String, targetLat: Double?, targetLon: Double?): List<LatLon>? {
        val root = JSONObject(jsonStr)
        val elements = root.optJSONArray("elements") ?: return null
        if (elements.length() == 0) return null

        val allWays = ArrayList<WayCandidate>()
        for (i in 0 until elements.length()) {
            val elem = elements.getJSONObject(i)
            val tags = elem.optJSONObject("tags")
            if (isPitOrServiceWay(tags)) continue

            val geom = elem.optJSONArray("geometry") ?: continue
            val pts = ArrayList<LatLon>(geom.length())
            for (j in 0 until geom.length()) {
                val pt = geom.getJSONObject(j)
                pts.add(LatLon(pt.getDouble("lat"), pt.getDouble("lon")))
            }
            if (pts.size >= 2) {
                val highway = tags?.optString("highway", "") ?: ""
                val sport = tags?.optString("sport", "") ?: ""
                val circuit = tags?.optString("circuit", "") ?: ""
                val leisure = tags?.optString("leisure", "") ?: ""

                val priority = when {
                    highway == "raceway" -> 3
                    sport == "motor" || circuit == "yes" -> 2
                    leisure == "track" -> 1
                    else -> 0
                }
                allWays.add(WayCandidate(pts, priority))
            }
        }
        if (allWays.isEmpty()) return null

        val maxPriority = allWays.maxOf { it.priority }
        val filtered = if (maxPriority > 0) {
            allWays.filter { it.priority == maxPriority }.map { it.points }.toMutableList()
        } else {
            allWays.map { it.points }.toMutableList()
        }
        return assembleBestLoop(filtered, targetLat, targetLon)
    }

    private fun isPitOrServiceWay(tags: JSONObject?): Boolean {
        if (tags == null) return false
        val service = tags.optString("service", "")
        if (service == "pit_lane" || service == "driveway" || service == "parking_aisle") return true
        if (tags.optString("highway", "") == "service") return true
        if (tags.optString("pit_lane", "") == "yes") return true
        val name = tags.optString("name", "")
        return name.isNotBlank() && PIT_NAME_REGEX.containsMatchIn(name)
    }

    private fun assembleBestLoop(
        ways: MutableList<List<LatLon>>,
        targetLat: Double?,
        targetLon: Double?
    ): List<LatLon>? {
        val components = ArrayList<List<LatLon>>()
        while (ways.isNotEmpty()) {
            val comp = ArrayList<LatLon>(ways.removeAt(0))
            var grew = true
            while (grew && ways.isNotEmpty()) {
                grew = false
                if (comp.size >= 4 && distApprox(comp.first(), comp.last()) < 35.0) break

                val nextTail = findBestJoin(comp[comp.size - 2], comp.last(), ways)
                if (nextTail != null) {
                    val w = ways.removeAt(nextTail.first)
                    val ordered = if (nextTail.second) w.reversed() else w
                    comp.addAll(ordered.drop(1))
                    grew = true
                    continue
                }

                val nextHead = findBestJoin(comp[1], comp.first(), ways)
                if (nextHead != null) {
                    val w = ways.removeAt(nextHead.first)
                    val ordered = if (nextHead.second) w else w.reversed()
                    comp.addAll(0, ordered.dropLast(1))
                    grew = true
                }
            }
            if (comp.size >= 3) components.add(comp)
        }
        if (components.isEmpty()) return null

        val target = if (targetLat != null && targetLon != null) LatLon(targetLat, targetLon) else null
        val pool = if (target != null) {
            components.filter { minDistToPoint(it, target) <= 300.0 }.ifEmpty { components }
        } else {
            components
        }

        return pool.maxWithOrNull(
            compareBy<List<LatLon>> { distApprox(it.first(), it.last()) <= 150.0 }
                .thenBy { polylineLengthM(it) }
                .thenByDescending { if (target != null) minDistToPoint(it, target) else 0.0 }
        )
    }

    private fun findBestJoin(prev: LatLon, end: LatLon, ways: List<List<LatLon>>): Pair<Int, Boolean>? {
        var bestIdx = -1
        var bestRev = false
        var bestScore = Double.MAX_VALUE
        val tx = (end.lon - prev.lon) * 111_320.0 * cos(Math.toRadians(end.lat))
        val ty = (end.lat - prev.lat) * 110_574.0
        val tLen = hypot(tx, ty)

        for (i in ways.indices) {
            val w = ways[i]
            val dHead = distApprox(end, w.first())
            if (dHead < 100.0) {
                val score = dHead + alignmentPenalty(tx, ty, tLen, w[0], w[1])
                if (score < bestScore) { bestScore = score; bestIdx = i; bestRev = false }
            }
            val dTail = distApprox(end, w.last())
            if (dTail < 100.0) {
                val score = dTail + alignmentPenalty(tx, ty, tLen, w[w.size - 1], w[w.size - 2])
                if (score < bestScore) { bestScore = score; bestIdx = i; bestRev = true }
            }
        }
        return if (bestIdx >= 0) Pair(bestIdx, bestRev) else null
    }

    private fun alignmentPenalty(tx: Double, ty: Double, tLen: Double, a: LatLon, b: LatLon): Double {
        if (tLen < 1e-3) return 0.0
        val wx = (b.lon - a.lon) * 111_320.0 * cos(Math.toRadians(a.lat))
        val wy = (b.lat - a.lat) * 110_574.0
        val wLen = hypot(wx, wy)
        if (wLen < 1e-3) return 0.0
        val cosA = ((tx * wx + ty * wy) / (tLen * wLen)).coerceIn(-1.0, 1.0)
        return (1.0 - cosA) * 25.0
    }

    private fun polylineLengthM(pts: List<LatLon>): Double {
        var len = 0.0
        for (i in 1 until pts.size) len += distApprox(pts[i - 1], pts[i])
        return len
    }

    private fun minDistToPoint(pts: List<LatLon>, target: LatLon): Double {
        var minD = Double.MAX_VALUE
        for (p in pts) {
            val d = distApprox(p, target)
            if (d < minD) minD = d
        }
        return minD
    }

    private fun distApprox(a: LatLon, b: LatLon): Double {
        val dx = (b.lon - a.lon) * 111_320.0 * cos(Math.toRadians(a.lat))
        val dy = (b.lat - a.lat) * 110_574.0
        return hypot(dx, dy)
    }
}
