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
import org.osmdroid.tileprovider.tilesource.ITileSource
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
    private lateinit var overlayRenderer: EditorOverlayRenderer
    private lateinit var editorToolbar: EditorToolbar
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
        overlayRenderer = EditorOverlayRenderer(map, dynamic, density, viewModel) { redraw() }
        editorToolbar = EditorToolbar(this, root, viewModel, gestureHandler, hint)
        editorToolbar.setupUI()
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
    internal fun isSatellite(): Boolean =
        SatelliteTileProvider.isSatellite(map.tileProvider.tileSource as? ITileSource)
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
                else "${viewModel.name} · Select a tool, then follow the map instructions."
            }
            EditorMode.FINISH_POS -> "Tap map to place FINISH line"
            EditorMode.SECTOR_POS -> "Tap map to place SECTOR line"
            EditorMode.PITIN_POS -> "Tap map to place PIT IN line"
            EditorMode.PITOUT_POS -> "Tap map to place PIT OUT line"
            EditorMode.FINISH_DIR, EditorMode.SECTOR_DIR,
            EditorMode.PITIN_DIR, EditorMode.PITOUT_DIR -> "Tap ahead in driving direction to set line heading"
            EditorMode.PADDOCK_ADD -> "PADDOCK: tap map to add polygon corners (${viewModel.paddock.size} added)"
            EditorMode.CENTERLINE -> "CENTERLINE: tap to add track points; drag markers to adjust"
            EditorMode.SET_DIR -> "Tap ahead to set the selected gate direction"
            else -> "Select a track tool or tap a gate to edit it"
        }
    }

    internal fun redraw() {
        map.overlays.removeAll(dynamic)
        dynamic.clear()
        overlayRenderer.drawGates()
        overlayRenderer.drawPaddock(viewModel.paddock)
        overlayRenderer.drawCenterline(viewModel.centerline)
        overlayRenderer.drawPaddockMarkers()
        map.invalidate()
        if (::editorToolbar.isInitialized) editorToolbar.refresh()
    }
    internal fun save() {
        if (viewModel.points.isEmpty()) { toast("Place at least the FINISH line"); return }
        if (viewModel.centerline.size >= 3) viewModel.centerlineAuto = false
        if ((viewModel.pitIn == null) != (viewModel.pitOut == null)) { toast("PIT lane requires both PIT IN and PIT OUT lines"); return }
        if (viewModel.paddock.size in 1..2) { toast("PADDOCK area requires at least 3 points"); return }
        val success = TrackSaver.saveCircuit(
            this, store, viewModel.name, viewModel.points, viewModel.pitIn, viewModel.pitOut,
            viewModel.paddock, viewModel.centerline, viewModel.centerlineAuto,
            viewModel.official, viewModel.ownerUid
        )
        if (success) { toast("Circuit saved successfully"); finish() } else { toast("Error saving circuit") }
    }

    internal fun toggleMapSource() {
        map.setTileSource(SatelliteTileProvider.toggle(map.tileProvider.tileSource as? ITileSource))
    }
}
