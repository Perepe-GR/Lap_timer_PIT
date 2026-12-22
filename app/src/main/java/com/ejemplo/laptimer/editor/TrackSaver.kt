package com.ejemplo.laptimer.editor

import android.content.Context
import com.ejemplo.laptimer.Circuit
import com.ejemplo.laptimer.CircuitStore
import com.ejemplo.laptimer.GatePoint
import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.firebase.FirebaseAuthManager

object TrackSaver {
    fun saveCircuit(
        context: Context,
        store: CircuitStore,
        name: String,
        points: List<GatePoint>,
        pitIn: GatePoint?,
        pitOut: GatePoint?,
        paddock: List<LatLon>,
        centerline: List<LatLon> = emptyList(),
        centerlineAuto: Boolean = false,
        official: Boolean = false,
        ownerUid: String? = null
    ): Boolean {
        if (points.isEmpty()) return false
        if ((pitIn == null) != (pitOut == null)) return false
        if (paddock.size in 1..2) return false
        val existing = store.list().firstOrNull { it.name == name }
        val c = Circuit(
            name, points[0], points.drop(1), pitIn, pitOut, ArrayList(paddock), ArrayList(centerline),
            if (centerline.size >= 3) false else centerlineAuto || centerline.size < 3,
            ownerUid ?: existing?.ownerUid ?: FirebaseAuthManager.currentUid(),
            official || existing?.official == true
        )
        store.save(c)
        store.activeName = name
        return true
    }
}
