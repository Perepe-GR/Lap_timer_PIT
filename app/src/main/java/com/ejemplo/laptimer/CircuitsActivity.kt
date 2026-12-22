package com.ejemplo.laptimer

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.ejemplo.laptimer.editor.MapEditorActivity
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import com.ejemplo.laptimer.firebase.AccountAuthDialog

/** Circuits management: select, create, edit, delete, import, export. */
class CircuitsActivity : PageActivity() {
    override val pageTitle: String = "Circuits"

    private lateinit var store: CircuitStore
    private lateinit var cloudSync: CircuitCloudSync

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importCircuit(uri)
        }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        store = CircuitStore(this)
        cloudSync = CircuitCloudSync(this)
        store.startAutoSync { runOnUiThread { rebuild() } }
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        refreshCircuits()
    }

    private fun refreshCircuits() {
        FirebaseAuthManager.currentUid()
        rebuild()
        cloudSync.sync { updatedCount -> if (updatedCount > 0) runOnUiThread { rebuild() } }
    }

    override fun build() {
        val account = TextView(this)
        val email = FirebaseAuthManager.currentEmail()
        account.text = if (email.isNullOrBlank()) "Account: Guest (Tap to Sign In)" else "Account: $email"
        account.setTextColor(colLime)
        account.setPadding(dp(12), dp(8), dp(12), dp(8))
        account.setOnClickListener {
            AccountAuthDialog.show(this) { refreshCircuits() }
        }
        content.addView(account)
        val active = store.loadActive()

        val c0 = card("Active Circuit")
        note(c0, active?.name ?: "None")
        if (active != null) {
            val boxes = if (active.hasPitLane) " · with PIT" else ""
            note(c0, "${active.sectorCount} sectors$boxes").setTextColor(colMuted)
        }

        val list = store.list()
        val currentUid = FirebaseAuthManager.currentUid()
        val c1 = card("Saved Circuits")
        if (list.isEmpty()) {
            note(c1, "No circuits saved.")
        } else {
            for (c in list) {
                val canEdit = !c.official && (c.ownerUid == null || c.ownerUid == currentUid)
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(0, dp(8), 0, 0)
                val isActive = c.name == active?.name
                val name = TextView(this)
                val badge = if (c.official) " [OFFICIAL]" else if (currentUid != null && c.ownerUid == currentUid) " [MINE]" else ""
                name.text = c.name + badge + (if (c.hasPitLane) "  · PIT" else "")
                name.textSize = 16f
                name.setTextColor(if (isActive) colLime else colText)
                row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(button("SELECT") {
                    store.activeName = c.name
                    toast("Active circuit: ${c.name}")
                    rebuild()
                })
                if (!canEdit) {
                    val action = button("CLONE") {
                        CircuitDialogs.cloneCircuit(this, store, c) {
                            toast("Circuit cloned: ${it.name}"); rebuild()
                        }
                    }
                    val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    params.marginStart = dp(8)
                    row.addView(action, params)
                } else {
                    val del = button("DELETE") { confirmDelete(c) }
                    val dlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    dlp.marginStart = dp(8)
                    row.addView(del, dlp)
                }
                c1.addView(row)
            }
        }

        val c2 = card("New Circuit")
        val etName = textField(c2, "Circuit Name", "", "Circuit name")
        rowOf(
            c2,
            button("ON MAP", true) { newCircuit(etName.text.toString().trim(), true) },
            button("BY RECONNAISSANCE") { newCircuit(etName.text.toString().trim(), false) }
        )

        val c3 = card("Active Circuit Actions")
        val activeEditable = active?.let { !it.official && (it.ownerUid == null || it.ownerUid == currentUid) } == true
        if (active != null) {
            val editLabel = if (activeEditable) "EDIT ON MAP (gate width, PIT & PADDOCK)" else "CLONE TO EDIT"
            addButton(c3, button(editLabel) {
                if (activeEditable) editOnMap()
                else CircuitDialogs.cloneCircuit(this, store, active) {
                    toast("Circuit cloned: ${it.name}")
                    rebuild()
                }
            })
        }
        addButton(c3, button("EXPORT") { exportCircuit() })
        addButton(c3, button("IMPORT CIRCUIT") { importLauncher.launch(arrayOf("*/*")) })
    }

    override fun onRestart() { super.onRestart(); rebuild() }

    private fun newCircuit(name: String, onMap: Boolean) {
        if (name.isEmpty()) { toast("Enter a circuit name"); return }
        if (onMap) {
            openMapEditor(name, true)
        } else {
            val i = Intent(this, MainActivity::class.java)
            i.putExtra("recon", name)
            startActivity(i)
        }
    }

    private fun openMapEditor(name: String, isNew: Boolean) {
        val i = Intent(this, MapEditorActivity::class.java)
        i.putExtra("name", name)
        i.putExtra("new", isNew)
        val pos = store.lastPosition()
        if (pos != null) {
            i.putExtra("lat", pos.first)
            i.putExtra("lon", pos.second)
        }
        startActivity(i)
    }

    private fun editOnMap() {
        val c = store.loadActive()
        if (c == null) { toast("No active circuit"); return }
        openMapEditor(c.name, false)
    }

    private fun confirmDelete(c: Circuit) {
        CircuitDialogs.confirmDelete(this, store, c) {
                if (store.activeName == c.name) store.activeName = null
                toast("Circuit deleted")
                rebuild()
        }
    }

    private fun exportCircuit() {
        val c = store.loadActive()
        if (c == null) { toast("No active circuit"); return }
        Export.share(this, c.name + ".json", c.toJson(), "application/json")
    }

    private fun importCircuit(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: throw IllegalStateException("Empty file")
            val c = Circuit.fromJson(text)
            store.save(c)
            store.activeName = c.name
            toast("Circuit imported: ${c.name}")
            rebuild()
        } catch (e: Exception) {
            toast("Could not import circuit: ${e.message}")
        }
    }
}
