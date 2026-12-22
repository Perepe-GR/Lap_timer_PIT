package com.ejemplo.laptimer

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.ejemplo.laptimer.firebase.FirebaseAuthManager

object CircuitDialogs {
    fun confirmDelete(context: Context, store: CircuitStore, source: Circuit, onDeleted: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle("Delete «${source.name}»")
            .setMessage("This will also delete reference marks and records. Saved session logs will not be affected.")
            .setPositiveButton("Delete") { _, _ ->
                store.deleteFromFirebase(source.name, true) { message ->
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                }
                onDeleted()
            }.setNegativeButton("Cancel", null).show()
    }

    fun cloneCircuit(context: Context, store: CircuitStore, source: Circuit, onCloned: (Circuit) -> Unit) {
        var name = "${source.name} Copy"
        var suffix = 2
        while (store.list().any { it.name.equals(name, ignoreCase = true) }) {
            name = "${source.name} Copy $suffix"
            suffix++
        }
        val copy = source.copy(name = name, official = false, ownerUid = FirebaseAuthManager.currentUid())
        store.save(copy)
        onCloned(copy)
    }
}