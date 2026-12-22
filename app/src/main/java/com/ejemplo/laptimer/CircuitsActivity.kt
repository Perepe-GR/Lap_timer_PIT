package com.ejemplo.laptimer

import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.ejemplo.laptimer.editor.MapEditorActivity
import com.ejemplo.laptimer.firebase.AccountAuthDialog
import com.ejemplo.laptimer.firebase.FirebaseAuthManager

class CircuitsActivity : PageActivity() {
    override val pageTitle = "Circuits"
    private lateinit var store: CircuitStore
    private lateinit var cloudSync: CircuitCloudSync
    private val adapters = mutableListOf<CircuitCarouselAdapter>()
    private var coverTarget: Circuit? = null
    private var isAdmin = false
    private lateinit var coverSync: CircuitCoverSync
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::importCircuit) }
    private val coverLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val circuit = coverTarget ?: return@registerForActivityResult
        if (uri != null && isAdmin) {
            val bytes = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes == null || bytes.isEmpty()) toast("Could not read selected image")
            else coverSync.upload(circuit, bytes) { rebuild() }
        }
    }
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        store = CircuitStore(this); cloudSync = CircuitCloudSync(this); coverSync = CircuitCoverSync(this)
        super.onCreate(savedInstanceState)
        store.startAutoSync { runOnUiThread { rebuild() } }
    }
    override fun onResume() { super.onResume(); refreshCircuits(); syncFromCloud() }
    private fun refreshCircuits() {
        FirebaseAuthManager.currentUid()
        FirebaseAuthManager.checkIsAdmin { result ->
            runOnUiThread {
                if (isAdmin != result) { isAdmin = result; rebuild() }
            }
        }
        rebuild()
    }
    private fun syncFromCloud() {
        cloudSync.sync(
            onSynced = { if (it > 0) rebuild() },
            onError = { message -> toast("Circuit sync failed: $message") }
        )
    }
    override fun build() {
        val account = TextView(this).apply {
            val email = FirebaseAuthManager.currentEmail(); text = if (email.isNullOrBlank()) "Account: Guest (Tap to Sign In)" else "Account: $email"
            setTextColor(ThemeManager.getTheme(this@CircuitsActivity).accent); setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                AccountAuthDialog.show(this@CircuitsActivity) {
                    refreshCircuits()
                    syncFromCloud()
                }
            }
        }
        content.addView(account)
        val active = store.loadActive(); val uid = FirebaseAuthManager.currentUid()
        val all = store.loadAll()
        val officials = all.filter { it.official }.sortedBy { it.name.lowercase() }
        val mine = all.filter { !it.official }.sortedBy { it.name.lowercase() }
        val activeCard = card("Active Circuit"); note(activeCard, active?.name ?: "None")
        active?.let { note(activeCard, "${it.sectorCount} sectors${if (it.hasPitLane) " Â· with PIT" else ""}").setTextColor(colMuted) }
        adapters.clear()
        val section = card("Saved Circuits")
        addCarousel(section, "OFFICIAL CIRCUITS", officials, active?.name, uid)
        addCarousel(section, "MY CIRCUITS", mine, active?.name, uid)
        val create = card("New Circuit"); val field = textField(create, "Circuit Name", "", "Circuit name")
        rowOf(create, button("ON MAP", true) { newCircuit(field.text.toString().trim(), true) }, button("BY RECONNAISSANCE") { newCircuit(field.text.toString().trim(), false) })
        val actions = card("Active Circuit Actions"); val editable = active?.let { !it.official && !uid.isNullOrBlank() && it.ownerUid == uid } == true
        if (active != null) addButton(actions, button(if (editable) "EDIT ON MAP (gate width, PIT & PADDOCK)" else "CLONE TO EDIT") { if (editable) editOnMap() else cloneCircuit(active) })
        addButton(actions, button("EXPORT") { exportCircuit() }); addButton(actions, button("IMPORT CIRCUIT") { importLauncher.launch(arrayOf("*/*")) })
    }
    private fun reloadLists() { rebuild() }
    private fun addCarousel(parent: LinearLayout, title: String, circuits: List<Circuit>, activeName: String?, uid: String?) {
        note(parent, title)
        if (circuits.isEmpty()) {
            if (title == "MY CIRCUITS") note(parent, "No personal circuits yet")
            else note(parent, "No official circuits available")
            return
        }
        val recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@CircuitsActivity, RecyclerView.HORIZONTAL, false)
            clipToPadding = false; setPadding(dp(8), dp(8), dp(8), dp(8)); overScrollMode = View.OVER_SCROLL_NEVER
        }
        val carousel = CircuitCarouselAdapter(this, ::selectCircuit, ::cloneCircuit, ::confirmDelete) { c ->
            if (isAdmin) { coverTarget = c; coverLauncher.launch(arrayOf("image/*")) }
        }
        adapters.add(carousel)
        carousel.circuits = circuits; carousel.activeName = activeName
        carousel.currentUid = uid; carousel.isAdmin = isAdmin; recycler.adapter = carousel
        PagerSnapHelper().attachToRecyclerView(recycler)
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val center = rv.width / 2f
                for (i in 0 until rv.childCount) {
                    val child = rv.getChildAt(i)
                    val distance = kotlin.math.abs(center - (child.left + child.right) / 2f) / center
                    val side = distance.coerceIn(0f, 1f)
                    child.scaleX = 1f - side * .08f; child.scaleY = child.scaleX
                    child.alpha = 1f - side * .20f
                }
            }
        })
        parent.addView(recycler, LinearLayout.LayoutParams(-1, dp(300)))
        recycler.post { activeName?.let { name ->
            val index = circuits.indexOfFirst { it.name == name }
            if (index >= 0) recycler.smoothScrollToPosition(index)
        } }
    }
    private fun selectCircuit(c: Circuit) {
        store.activeName = c.name
        adapters.forEach { it.activeName = c.name; it.notifyDataSetChanged() }
    }
    private fun cloneCircuit(c: Circuit) { CircuitDialogs.cloneCircuit(this, store, c) { reloadLists() } }
    private fun newCircuit(name: String, onMap: Boolean) {
        if (name.isEmpty()) { toast("Enter a circuit name"); return }
        if (onMap) openMapEditor(name, true) else startActivity(Intent(this, MainActivity::class.java).putExtra("recon", name))
    }
    private fun openMapEditor(name: String, isNew: Boolean) {
        val intent = Intent(this, MapEditorActivity::class.java).putExtra("name", name).putExtra("new", isNew)
        store.lastPosition()?.let { intent.putExtra("lat", it.first); intent.putExtra("lon", it.second) }; startActivity(intent)
    }
    private fun editOnMap() { val c = store.loadActive() ?: return; openMapEditor(c.name, false) }
    private fun confirmDelete(c: Circuit) { CircuitDialogs.confirmDelete(this, store, c) { if (store.activeName == c.name) store.activeName = null; reloadLists() } }
    private fun exportCircuit() { val c = store.loadActive() ?: return; Export.share(this, c.name + ".json", c.toJson(), "application/json") }
    private fun importCircuit(uri: Uri) { runCatching { Circuit.fromJson(contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Empty file")) }.onSuccess { store.save(it); store.activeName = it.name; rebuild() }.onFailure { toast("Could not import circuit: ${it.message}") } }
}
