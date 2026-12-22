package com.ejemplo.laptimer.editor

import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex

/** Esri World Imagery source, matching the web circuit editor tile endpoint. */
object SatelliteTileProvider {
    private val satellite = object : OnlineTileSourceBase(
        "EsriWorldImagery", 1, 19, 256, ".jpg",
        arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
    ) {
        override fun getTileURLString(tileIndex: Long): String = baseUrl +
            MapTileIndex.getZoom(tileIndex) + "/" + MapTileIndex.getY(tileIndex) + "/" +
            MapTileIndex.getX(tileIndex) + mImageFilenameEnding
    }

    fun getSatelliteSource(): ITileSource = satellite
    fun getMapSource(): ITileSource = TileSourceFactory.MAPNIK
    fun isSatellite(source: ITileSource?): Boolean = source?.name() == satellite.name()
    fun toggle(current: ITileSource?): ITileSource =
        if (isSatellite(current)) getMapSource() else getSatelliteSource()
}