package com.ejemplo.laptimer

import android.content.Context
import org.json.JSONObject
import kotlin.math.atan2

object DemoCircuit {
    var NAME = "Karting Empuriabrava"
    lateinit var frame: LocalFrame; private set
    var LENGTH = 0.0; private set
    var PIT_LENGTH = 0.0; private set
    var hasPitLane = false; private set
    lateinit var circuit: Circuit; private set
    private val trackCoords = ArrayList<Pair<Double, Double>>()
    private val trackDists = ArrayList<Double>()
    private val speeds = ArrayList<Double>()
    private val pitCoords = ArrayList<Pair<Double, Double>>()
    private val pitDists = ArrayList<Double>()
    private var initialized = false
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context
        if (initialized) return
        try {
            val root = JSONObject(context.resources.openRawResource(R.raw.demo_circuit).bufferedReader().use { it.readText() })
            val features = root.getJSONArray("features")
            var finish: GatePoint? = null; var pitIn: GatePoint? = null; var pitOut: GatePoint? = null
            val sectors = ArrayList<GatePoint>(); val line = ArrayList<LatLon>()
            var lat = 42.260149; var lon = 3.11234
            for (i in 0 until features.length()) {
                val f = features.getJSONObject(i); val prop = f.getJSONObject("properties")
                val type = prop.optString("type", ""); val geom = f.getJSONObject("geometry")
                if (geom.getString("type") == "LineString" && type == "circuit_line") {
                    val coords = geom.getJSONArray("coordinates")
                    for (j in 0 until coords.length()) { val p = coords.getJSONArray(j); lon=p.getDouble(0); lat=p.getDouble(1); line.add(LatLon(lat,lon)) }
                } else if (geom.getString("type") == "Point") {
                    val p = geom.getJSONArray("coordinates")
                    val gp = GatePoint(p.getDouble(1), p.getDouble(0), prop.optDouble("rumbo", 0.0), prop.optDouble("anchoIzq", 2.0), prop.optDouble("anchoDer", 2.0))
                    when (type) { "meta" -> finish=gp; "sector" -> sectors.add(gp); "boxes_entrada" -> pitIn=gp; "boxes_salida" -> pitOut=gp }
                }
            }
            val c = Circuit(NAME, finish ?: GatePoint(lat,lon,0.0,2.0,2.0), sectors, pitIn, pitOut, centerline=line)
            initWithCircuit(c); initialized = true
        } catch (_: Exception) {
            initWithCircuit(Circuit(NAME, GatePoint(42.260149,3.11234,0.0,2.0,2.0), emptyList()))
            initialized = true
        }
        DemoRealReplay.clear()
    }

    fun initWithCircuit(c: Circuit, ctx: Context? = appContext) {
        if (ctx != null) appContext = ctx.applicationContext
        circuit = c; NAME = c.name; val path = DemoPathBuilder.build(c)
        frame = path.frame; trackCoords.clear(); trackCoords.addAll(path.trackPoints)
        trackDists.clear(); trackDists.addAll(path.cumDist); speeds.clear(); speeds.addAll(path.speedsMs)
        pitCoords.clear(); pitCoords.addAll(path.pitPoints); pitDists.clear(); pitDists.addAll(path.pitCumDist)
        LENGTH = trackDists.lastOrNull() ?: 0.0; PIT_LENGTH = pitDists.lastOrNull() ?: 0.0
        hasPitLane = path.hasPitLane
        appContext?.let { DemoRealReplay.loadForCircuit(it, c) }
        initialized = true
    }

    private fun wrap(s: Double) = if (LENGTH > 0) ((s % LENGTH) + LENGTH) % LENGTH else 0.0
    private fun poseAt(points: List<Pair<Double, Double>>, dists: List<Double>, value: Double, loop: Boolean): DoubleArray {
        if (points.size < 2) return doubleArrayOf(0.0,0.0,0.0)
        val s = if (loop) wrap(value) else value.coerceIn(0.0, dists.last())
        val i = (0 until dists.size-1).firstOrNull { s <= dists[it+1] } ?: dists.size-2
        val span = dists[i+1]-dists[i]; val t = if (span < 1e-6) 0.0 else (s-dists[i])/span
        val a=points[i]; val b=points[i+1]
        return doubleArrayOf(a.first+t*(b.first-a.first),a.second+t*(b.second-a.second),
            ((Math.toDegrees(atan2(b.first-a.first,b.second-a.second))%360)+360)%360)
    }
    fun pose(s: Double) = poseAt(trackCoords, trackDists, s, true)
    fun pitPose(u: Double) = if (hasPitLane) poseAt(pitCoords,pitDists,u,false) else pose(u)
    fun speedMs(s: Double): Double {
        if (speeds.isEmpty()) return 15.0
        val i = (trackDists.indices).minByOrNull { kotlin.math.abs(trackDists[it]-wrap(s)) } ?: 0
        return speeds[i]
    }
}