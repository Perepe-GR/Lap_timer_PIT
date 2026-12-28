package com.ejemplo.laptimer.editor

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.osmdroid.config.Configuration
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import com.ejemplo.laptimer.CircuitStore
import com.ejemplo.laptimer.ThemeColors
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import java.io.File

internal class MapEditorSetup(private val activity: MapEditorActivity) {
    fun configureAndLoad(store: CircuitStore): MapEditorViewModel {
        val cfg = Configuration.getInstance()
        cfg.load(activity.applicationContext, activity.getSharedPreferences("osm", android.content.Context.MODE_PRIVATE))
        cfg.userAgentValue = activity.packageName
        cfg.osmdroidBasePath = File(activity.cacheDir, "osmdroid")
        cfg.osmdroidTileCache = File(activity.cacheDir, "osmdroid/tiles")

        val viewModel = MapEditorViewModel().apply {
            name = activity.intent.getStringExtra("name") ?: "Circuit"
            gpsLat = activity.intent.getDoubleExtra("lat", Double.NaN)
            gpsLon = activity.intent.getDoubleExtra("lon", Double.NaN)
            official = false
            ownerUid = FirebaseAuthManager.currentUid()
        }
        if (!activity.intent.getBooleanExtra("new", false)) {
            store.list().firstOrNull { it.name == viewModel.name }?.let { circuit ->
                viewModel.points.add(circuit.finish)
                viewModel.points.addAll(circuit.sectors)
                viewModel.pitIn = circuit.pitIn
                viewModel.pitOut = circuit.pitOut
                viewModel.paddock.addAll(circuit.paddock)
                viewModel.centerline.addAll(circuit.centerline)
                viewModel.centerlineAuto = circuit.centerlineAuto
                viewModel.official = circuit.official
                viewModel.ownerUid = circuit.ownerUid
            }
        }
        return viewModel
    }

    fun createMap(root: FrameLayout): MapView = MapView(activity).apply {
        setTileSource(SatelliteTileProvider.getSatelliteSource())
        setMultiTouchControls(true)
        maxZoomLevel = 22.0
        root.addView(this, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    fun createHint(root: FrameLayout): TextView {
        val density = activity.resources.displayMetrics.density
        return TextView(activity).apply {
            setTextColor(ThemeColors.white)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(ThemeColors.hintScrim)
                cornerRadius = 8f * density
            }
            val padH = (14 * density).toInt()
            val padV = (6 * density).toInt()
            setPadding(padH, padV, padH, padV)
            gravity = Gravity.CENTER
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            )
            params.topMargin = (10 * density).toInt()
            root.addView(this, params)
        }
    }

    fun initMapPosition(map: MapView, viewModel: MapEditorViewModel) {
        val targetZoom = 18.0
        when {
            viewModel.points.isNotEmpty() -> {
                map.controller.setZoom(targetZoom)
                map.controller.setCenter(GeoPoint(viewModel.points[0].lat, viewModel.points[0].lon))
            }
            !viewModel.gpsLat.isNaN() -> {
                map.controller.setZoom(targetZoom)
                map.controller.setCenter(GeoPoint(viewModel.gpsLat, viewModel.gpsLon))
            }
            else -> {
                map.controller.setZoom(6.0)
                map.controller.setCenter(GeoPoint(40.4, -3.7))
            }
        }
    }
}