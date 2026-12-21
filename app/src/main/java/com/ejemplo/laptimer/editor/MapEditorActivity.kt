package com.ejemplo.laptimer.editor

import android.os.Bundle
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import com.ejemplo.laptimer.CircuitStore
import java.util.Locale

class MapEditorActivity : AppCompatActivity() {

    internal lateinit var map: MapView
    internal lateinit var hint: TextView
    internal lateinit var store: CircuitStore
    internal lateinit var viewModel: MapEditorViewModel
    internal lateinit var gestureHandler: EditorGestureHandler
    internal lateinit var traceRenderer: TraceOverlayRenderer
    private val dynamic = ArrayList<Overlay>()
    private val density get() = resources.displayMetrics.density
    private lateinit var setup: MapEditorSetup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        store = CircuitStore(this)
        setup = MapEditorSetup(this)
        viewModel = setup.configureAndLoad(store)

        val root = FrameLayout(this)
        map = setup.createMap(root)

        traceRenderer = TraceOverlayRenderer(map)
        lifecycleScope.launch {
            viewModel.referenceTrace.collectLatest { trace -> traceRenderer.renderTrace(trace, lifecycleScope) }
        }

        hint = setup.createHint(root)

        gestureHandler = EditorGestureHandler(
            this, map, viewModel, dynamic, density,
            { redraw() }, { updateHint() }, { msg -> toast(msg) }
        )

        EditorToolbar(this, root, viewModel, gestureHandler, hint).setupUI()
        setContentView(root)

        map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { gestureHandler.onTap(p); return true }
            override fun longPressHelper(p: GeoPoint): Boolean = false
        }))

        setup.initMapPosition(map, viewModel); redraw(); updateHint()
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { map.onPause(); super.onPause() }

    internal fun toast(msg: String) { /* disabled per UI contract */ }

    fun showSearchDialog() {
        val input = android.widget.EditText(this).apply {
            hint = "Search circuit or city (e.g. Montmelo, Jerez, Spa)"
            setSingleLine()
            val pad = (16 * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Search Location on Map")
            .setView(input)
            .setPositiveButton("Search") { _, _ ->
                val query = input.text.toString().trim()
                if (query.isNotBlank()) performSearch(query)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun performSearch(query: String) {
        toast("Searching '$query'...")
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val results = NominatimSearchHelper.search(query)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (results.isEmpty()) {
                    toast("No locations found for '$query'")
                } else if (results.size == 1) {
                    val res = results.first()
                    map.controller.setZoom(17.5)
                    map.controller.animateTo(GeoPoint(res.lat, res.lon))
                    toast("Centered on ${res.name.take(40)}")
                } else {
                    val names = results.map { it.name }.toTypedArray()
                    androidx.appcompat.app.AlertDialog.Builder(this@MapEditorActivity)
                        .setTitle("Select Location")
                        .setItems(names) { _, which ->
                            val selected = results[which]
                            map.controller.setZoom(17.5)
                            map.controller.animateTo(GeoPoint(selected.lat, selected.lon))
                            toast("Centered on ${selected.name.take(40)}")
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
        }
    }

    internal fun updateHint() {
        hint.text = when (viewModel.mode) {
            EditorMode.IDLE -> {
                val g = viewModel.getSel()
                if (g != null) String.format(Locale.US, "Â«%sÂ» Â· %s Â· left %.0f m Â· right %.0f m", viewModel.name, viewModel.selName(), g.leftM, g.rightM)
                else "Â«${viewModel.name}Â» Â· Tap + FINISH, + SECTOR, + PIT IN / PIT OUT, or + PADDOCK."
            }
            EditorMode.FINISH_POS -> "Tap map to place the FINISH line."
            EditorMode.SECTOR_POS -> "Tap map to place sector line."
            EditorMode.PITIN_POS -> "Tap map to place PIT IN line."
            EditorMode.PITOUT_POS -> "Tap map to place PIT OUT line."
            EditorMode.PADDOCK_ADD -> "PADDOCK: tap map to place vertices (${viewModel.paddock.size} added)."
            else -> "Now tap a point in driving direction."
        }
    }

    internal fun redraw() {
        map.overlays.removeAll(dynamic); dynamic.clear()

        for (i in viewModel.points.indices) {
            val idx = i
            gestureHandler.drawGate(
                viewModel.points[idx], if (idx == 0) "M" else idx.toString(),
                if (idx == 0) MapEditorViewModel.COL_FINISH else MapEditorViewModel.COL_SECTOR, idx,
                { lat, lon -> if (idx in viewModel.points.indices) viewModel.points[idx] = viewModel.points[idx].copy(lat = lat, lon = lon) },
                { l, r -> if (idx in viewModel.points.indices) viewModel.points[idx] = viewModel.points[idx].copy(leftM = l, rightM = r) }
            )
        }
        viewModel.pitIn?.let { g ->
            gestureHandler.drawGate(g, "E", MapEditorViewModel.COL_PIT, MapEditorViewModel.SEL_PIT_IN,
                { lat, lon -> viewModel.pitIn = viewModel.pitIn?.copy(lat = lat, lon = lon) },
                { l, r -> viewModel.pitIn = viewModel.pitIn?.copy(leftM = l, rightM = r) }
            )
        }
        viewModel.pitOut?.let { g ->
            gestureHandler.drawGate(g, "S", MapEditorViewModel.COL_PIT, MapEditorViewModel.SEL_PIT_OUT,
                { lat, lon -> viewModel.pitOut = viewModel.pitOut?.copy(lat = lat, lon = lon) },
                { l, r -> viewModel.pitOut = viewModel.pitOut?.copy(leftM = l, rightM = r) }
            )
        }

        if (viewModel.paddock.size >= 2) {
            val poly = Polygon(map).apply {
                points = viewModel.paddock.map { GeoPoint(it.lat, it.lon) }
                fillPaint.color = 0x33E879F9
                outlinePaint.color = MapEditorViewModel.COL_PADDOCK
                outlinePaint.strokeWidth = 3f * density
            }
            dynamic.add(poly); map.overlays.add(poly)
        }
        for (i in viewModel.paddock.indices) {
            val idx = i; val m = Marker(map)
            m.position = GeoPoint(viewModel.paddock[idx].lat, viewModel.paddock[idx].lon)
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); m.isDraggable = true
            m.setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                override fun onMarkerDrag(marker: Marker?) {}
                override fun onMarkerDragStart(marker: Marker?) {}
                override fun onMarkerDragEnd(marker: Marker?) {
                    val mp = marker?.position ?: return
                    if (idx in viewModel.paddock.indices) viewModel.paddock[idx] = com.ejemplo.laptimer.LatLon(mp.latitude, mp.longitude)
                    map.post { redraw() }
                }
            })
            dynamic.add(m); map.overlays.add(m)
        }

        if (viewModel.centerline.size >= 2) {
            val pl = org.osmdroid.views.overlay.Polyline(map).apply {
                setPoints(viewModel.centerline.map { GeoPoint(it.lat, it.lon) })
                outlinePaint.color = MapEditorViewModel.COL_CENTERLINE
                outlinePaint.strokeWidth = 3f * density
            }
            dynamic.add(pl); map.overlays.add(pl)
        }

        map.invalidate()
    }

    internal fun save() {
        if (viewModel.points.isEmpty()) { toast("Place at least the FINISH line"); return }
        if ((viewModel.pitIn == null) != (viewModel.pitOut == null)) { toast("PIT lane requires both PIT IN and PIT OUT lines"); return }
        if (viewModel.paddock.size in 1..2) { toast("PADDOCK area requires at least 3 points"); return }
        val success = TrackSaver.saveCircuit(this, store, viewModel.name, viewModel.points, viewModel.pitIn, viewModel.pitOut, viewModel.paddock, viewModel.centerline)
        if (success) { toast("Circuit saved successfully"); finish() } else { toast("Error saving circuit") }
    }
}
