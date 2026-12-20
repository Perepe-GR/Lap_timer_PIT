package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.LatLon
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

object OsmCenterlineFetcher {

    private const val OVERPASS_URL = "https://overpass-api.de/api/interpreter"

    /**
     * Consulta OpenStreetMap (Overpass API) per descarregar el traçat del circuit
     * (highway=raceway, leisure=track, sport=motor, circuit=yes) al voltant de les coordenades
     * amb un radi de 10 km per cobrir circuits molt llargs (com Nürburgring Nordschleife).
     */
    fun fetch(lat: Double, lon: Double, radiusM: Int = 10000): List<LatLon>? {
        return try {
            val query = String.format(
                Locale.US,
                "[out:json][timeout:20];(way[\"highway\"=\"raceway\"](around:%d,%.6f,%.6f);way[\"leisure\"=\"track\"](around:%d,%.6f,%.6f);way[\"sport\"=\"motor\"](around:%d,%.6f,%.6f);way[\"circuit\"=\"yes\"](around:%d,%.6f,%.6f););out geom;",
                radiusM, lat, lon, radiusM, lat, lon, radiusM, lat, lon, radiusM, lat, lon
            )

            val url = URL(OVERPASS_URL)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
            conn.setRequestProperty("User-Agent", "LapTimer/2.6.0")

            val postData = "data=" + URLEncoder.encode(query, "UTF-8")
            OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(postData) }

            if (conn.responseCode != 200) {
                conn.disconnect()
                return null
            }

            val response = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
            conn.disconnect()

            parseOverpassResponse(response, lat, lon)
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseOverpassResponse(
        jsonStr: String,
        targetLat: Double? = null,
        targetLon: Double? = null
    ): List<LatLon>? = OsmWayAssembler.parse(jsonStr, targetLat, targetLon)
}
