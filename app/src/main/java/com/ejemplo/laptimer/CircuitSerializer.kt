package com.ejemplo.laptimer;

import org.json.JSONArray;
import org.json.JSONObject;

object CircuitSerializer {

    fun toJson(circuit: Circuit): String {
        val o = JSONObject()
        o.put("nombre", circuit.name)
        o.put("ownerUid", circuit.ownerUid)
        o.put("official", circuit.official)
        circuit.coverUrl?.let { o.put("coverUrl", it) }
        o.put("meta", pointToJson(circuit.finish))
        val arr = JSONArray()
        for (p in circuit.sectors) arr.put(pointToJson(p))
        o.put("sectores", arr)
        circuit.pitIn?.let { o.put("boxesEntrada", pointToJson(it)) }
        circuit.pitOut?.let { o.put("boxesSalida", pointToJson(it)) }
        if (circuit.hasPaddock) {
            val pa = JSONArray()
            for (v in circuit.paddock) pa.put(JSONArray().put(v.lat).put(v.lon))
            o.put("paddock", pa)
        }
        if (circuit.hasCenterline) {
            val ca = JSONArray()
            for (v in circuit.centerline) ca.put(JSONArray().put(v.lat).put(v.lon))
            o.put("centerline", ca)
            if (circuit.centerlineAuto) o.put("centerlineAuto", true)
        }
        val demo = circuit.demo
        if (demo.hasRealDemo || demo.demoUpdatedAt != 0L || demo.bestOverallLapMs != null) {
            val d = JSONObject()
            d.put("hasRealDemo", demo.hasRealDemo)
            d.put("demoUpdatedAt", demo.demoUpdatedAt)
            demo.bestOverallLapMs?.let { d.put("bestOverallLapMs", it) }
            o.put("demo", d)
        }
        return o.toString(2)
    }

    fun pointToJson(p: GatePoint): JSONObject {
        val o = legacyPoint(p)
        o.put("anchoIzq", p.leftM)
        o.put("anchoDer", p.rightM)
        return o
    }

    private fun legacyPoint(p: GatePoint): JSONObject {
        val o = JSONObject()
        o.put("lat", p.lat)
        o.put("lon", p.lon)
        o.put("rumbo", p.headingDeg)
        return o
    }

    fun pointFromJson(o: JSONObject): GatePoint =
        GatePoint(
            o.getDouble("lat"), o.getDouble("lon"), o.getDouble("rumbo"),
            o.optDouble("anchoIzq", DEFAULT_HALF_WIDTH_M),
            o.optDouble("anchoDer", DEFAULT_HALF_WIDTH_M)
        )

    fun fromJson(text: String): Circuit {
        val o = JSONObject(text)
        val arr = o.optJSONArray("sectores") ?: JSONArray()
        val list = ArrayList<GatePoint>()
        for (i in 0 until arr.length()) list.add(pointFromJson(arr.getJSONObject(i)))
        val pin = o.optJSONObject("boxesEntrada")?.let { pointFromJson(it) }
        val pout = o.optJSONObject("boxesSalida")?.let { pointFromJson(it) }
        val pad = ArrayList<LatLon>()
        val pa = o.optJSONArray("paddock")
        if (pa != null) {
            for (i in 0 until pa.length()) {
                val v = pa.getJSONArray(i)
                pad.add(LatLon(v.getDouble(0), v.getDouble(1)))
            }
        }
        val cl = ArrayList<LatLon>()
        val ca = o.optJSONArray("centerline")
        if (ca != null) {
            for (i in 0 until ca.length()) {
                val v = ca.getJSONArray(i)
                cl.add(LatLon(v.getDouble(0), v.getDouble(1)))
            }
        }
        val demoObj = o.optJSONObject("demo")
        val demo = if (demoObj == null) CircuitDemoState() else CircuitDemoState(
            demoObj.optBoolean("hasRealDemo", false),
            demoObj.optLong("demoUpdatedAt", 0L),
            if (demoObj.has("bestOverallLapMs") && !demoObj.isNull("bestOverallLapMs"))
                demoObj.getLong("bestOverallLapMs") else null
        )
        return Circuit(
            o.getString("nombre"), pointFromJson(o.getJSONObject("meta")),
            list, pin, pout, pad, cl, o.optBoolean("centerlineAuto", false),
            o.optString("ownerUid").takeIf { it.isNotBlank() && it != "null" },
            o.optBoolean("official", false),
            o.optString("coverUrl").takeIf { it.isNotBlank() && it != "null" },
            demo
        )
    }

}