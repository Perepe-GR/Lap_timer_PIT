(function () {
    const defaultWidth = 5;
    let map, layerGroup, circuitKey = null, circuitName = '', stage = 'FINISH', finish = null;
    let sectors = [], pitIn = null, pitOut = null, paddock = [], pendingFinish = null;
    const $ = id => document.getElementById(id);

    function ensurePanel() {
        if ($('circuit-editor-modal')) return;
        const modal = document.createElement('div');
        modal.id = 'circuit-editor-modal';
        modal.className = 'hidden fixed inset-0 z-[2000] bg-slate-950/90 p-3 md:p-8';
        modal.innerHTML = `<div class="mx-auto flex h-full max-w-7xl flex-col overflow-hidden rounded-xl border border-slate-700 bg-slate-800 shadow-2xl">
          <div class="flex items-center justify-between border-b border-slate-700 p-4"><div><h2 class="text-lg font-bold text-sky-400">Circuit Editor</h2><p id="circuit-editor-status" class="text-xs text-slate-400">Click on the map to place FINISH.</p></div><button id="circuit-close" class="rounded bg-slate-700 px-3 py-2 text-sm font-bold">CLOSE</button></div>
          <div class="grid min-h-0 flex-1 grid-cols-1 md:grid-cols-[300px_1fr]"><aside class="space-y-3 overflow-y-auto border-r border-slate-700 p-4">
            <label class="block text-xs font-bold uppercase text-slate-400">Circuit Name<input id="circuit-name" class="mt-1 w-full rounded border border-slate-600 bg-slate-900 px-3 py-2 text-sm text-white"></label>
            <div class="grid grid-cols-2 gap-2"><label class="text-xs text-slate-400">Left width (m)<input id="width-left" type="number" min="0.1" step="0.5" value="5" class="mt-1 w-full rounded bg-slate-900 p-2 text-white"></label><label class="text-xs text-slate-400">Right width (m)<input id="width-right" type="number" min="0.1" step="0.5" value="5" class="mt-1 w-full rounded bg-slate-900 p-2 text-white"></label></div>
            <div class="grid grid-cols-2 gap-2"><button data-stage="FINISH" class="stage-btn rounded bg-sky-700 p-2 text-xs font-bold">FINISH</button><button data-stage="SECTOR" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">ADD SECTOR</button><button data-stage="PIT IN" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">PIT IN</button><button data-stage="PIT OUT" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">PIT OUT</button><button data-stage="PADDOCK" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">PADDOCK</button><button id="paddock-finish" class="rounded bg-slate-700 p-2 text-xs font-bold">FINISH PADDOCK</button></div>
            <p class="text-xs leading-relaxed text-slate-400">Place FINISH, then click again to set its heading. Add sectors and optional pit gates. For PADDOCK, click polygon corners then finish.</p>
            <div class="grid grid-cols-2 gap-2"><button id="circuit-import" class="rounded bg-slate-700 p-2 text-xs font-bold">IMPORT JSON</button><button id="circuit-export" class="rounded bg-slate-700 p-2 text-xs font-bold">EXPORT JSON</button><button id="circuit-save" class="col-span-2 rounded bg-emerald-700 p-2 text-xs font-bold">SAVE CIRCUIT</button></div>
            <input id="circuit-file" type="file" accept=".json,application/json" class="hidden">
          </aside><div id="circuit-map" class="min-h-[50vh] md:min-h-0"></div></div>
        </div>`;
        document.body.appendChild(modal);
        $('circuit-close').onclick = close;
        $('circuit-save').onclick = save;
        $('circuit-export').onclick = exportJson;
        $('circuit-import').onclick = () => $('circuit-file').click();
        $('circuit-file').onchange = importJson;
        $('paddock-finish').onclick = finishPaddock;
        document.querySelectorAll('.stage-btn').forEach(button => button.onclick = () => setStage(button.dataset.stage));
    }

    function open(key, data) {
        ensurePanel();
        circuitKey = key || null;
        reset();
        if (data) {
            circuitName = data.name || '';
            try { readCircuit(typeof data.geojson === 'string' ? JSON.parse(data.geojson) : data.geojson); } catch (error) { alert('Unable to read circuit geometry: ' + error.message); }
        }
        $('circuit-name').value = circuitName;
        $('circuit-editor-modal').classList.remove('hidden');
        if (!map) {
            map = L.map('circuit-map').setView([41.4, 2.1], 13);
            L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}', { attribution: 'Tiles © Esri', maxZoom: 19 }).addTo(map);
            layerGroup = L.layerGroup().addTo(map);
            map.on('click', onMapClick);
        }
        setTimeout(() => { map.invalidateSize(); draw(); }, 100);
        setStage('FINISH');
    }
    function reset() { finish = null; sectors = []; pitIn = null; pitOut = null; paddock = []; pendingFinish = null; }
    function close() { $('circuit-editor-modal').classList.add('hidden'); }
    function setStage(next) { stage = next; pendingFinish = null; $('circuit-editor-status').textContent = next === 'PADDOCK' ? 'Click map corners to draw paddock, then finish polygon.' : next === 'FINISH' ? 'Click once to place FINISH, then click again to set heading.' : `Click on the map to place ${next === 'SECTOR' ? 'S' + (sectors.length + 1) : next}.`; }
    function point(latlng, heading) { return { lat: latlng.lat, lon: latlng.lng, rumbo: heading || 0, anchoIzq: Number($('width-left').value) || defaultWidth, anchoDer: Number($('width-right').value) || defaultWidth }; }
    function onMapClick(event) {
        if (stage === 'PADDOCK') { paddock.push([event.latlng.lat, event.latlng.lng]); draw(); return; }
        if (stage === 'FINISH' && pendingFinish) {
            const a = map.latLngToLayerPoint([pendingFinish.lat, pendingFinish.lon]);
            const b = map.latLngToLayerPoint(event.latlng);
            finish = point(pendingFinish, (Math.atan2(b.x - a.x, a.y - b.y) * 180 / Math.PI + 360) % 360);
            pendingFinish = null; draw(); setStage('SECTOR'); return;
        }
        if (stage === 'FINISH') { pendingFinish = event.latlng; $('circuit-editor-status').textContent = 'Click a second point along the direction of travel to set heading.'; }
        else if (stage === 'SECTOR') sectors.push(point(event.latlng, 0));
        else if (stage === 'PIT IN') pitIn = point(event.latlng, 0);
        else if (stage === 'PIT OUT') pitOut = point(event.latlng, 0);
        draw();
    }
    function drawGate(p, label, color) { if (!p) return; L.circleMarker([p.lat, p.lon], { radius: 7, color, fillColor: color, fillOpacity: 1 }).bindTooltip(label).addTo(layerGroup); }
    function draw() {
        if (!layerGroup) return;
        layerGroup.clearLayers();
        drawGate(finish, 'FINISH', '#22c55e'); sectors.forEach((p, i) => drawGate(p, 'S' + (i + 1), '#38bdf8'));
        drawGate(pitIn, 'PIT IN', '#f59e0b'); drawGate(pitOut, 'PIT OUT', '#f97316');
        if (pendingFinish) drawGate({ lat: pendingFinish.lat, lon: pendingFinish.lng }, 'Set heading', '#fff');
        if (paddock.length) L.polygon(paddock, { color: '#a78bfa', fillOpacity: 0.2 }).addTo(layerGroup);
        const locations = [finish, ...sectors, pitIn, pitOut].filter(Boolean).map(p => [p.lat, p.lon]).concat(paddock);
        if (locations.length) map.fitBounds(L.latLngBounds(locations).pad(0.2), { maxZoom: 17 });
    }
    function finishPaddock() { if (paddock.length < 3) { alert('Add at least three paddock corners.'); return; } setStage('SECTOR'); draw(); }
    function circuitJson() {
        if (!finish) throw new Error('Place the FINISH gate and set its heading first.');
        const result = { nombre: $('circuit-name').value.trim(), meta: finish, sectores: sectors };
        if (!result.nombre) throw new Error('Enter a circuit name.');
        if (pitIn) result.boxesEntrada = pitIn;
        if (pitOut) result.boxesSalida = pitOut;
        if (paddock.length >= 3) result.paddock = paddock;
        return result;
    }
    function readCircuit(data) {
        if (!data || !data.meta || !Array.isArray(data.sectores)) throw new Error('JSON must contain meta and sectores.');
        circuitName = data.nombre || circuitName;
        finish = data.meta; sectors = data.sectores; pitIn = data.boxesEntrada || null; pitOut = data.boxesSalida || null;
        paddock = Array.isArray(data.paddock) ? data.paddock : [];
    }
    async function save() {
        try {
            if (!window.pitFirebaseDb || !firebase.auth().currentUser) throw new Error('Sign in before saving circuits.');
            const geometry = circuitJson();
            const ref = window.pitFirebaseDb.ref('circuits');
            const target = circuitKey ? ref.child(circuitKey) : ref.push();
            circuitKey = target.key;
            await target.set({ name: geometry.nombre, sectorCount: geometry.sectores.length, signature: JSON.stringify(geometry), updatedAt: Date.now(), geojson: JSON.stringify(geometry) });
            alert('Circuit saved successfully.'); close();
        } catch (error) { alert('Could not save circuit: ' + error.message); }
    }
    function exportJson() {
        try { const blob = new Blob([JSON.stringify(circuitJson(), null, 2)], { type: 'application/json' }); const url = URL.createObjectURL(blob); const link = document.createElement('a'); link.href = url; link.download = `${$('circuit-name').value.trim() || 'circuit'}.json`; link.click(); URL.revokeObjectURL(url); }
        catch (error) { alert(error.message); }
    }
    function importJson(event) {
        const file = event.target.files[0]; if (!file) return;
        const reader = new FileReader();
        reader.onload = () => { try { readCircuit(JSON.parse(reader.result)); $('circuit-name').value = circuitName; draw(); } catch (error) { alert('Invalid circuit JSON: ' + error.message); } };
        reader.readAsText(file); event.target.value = '';
    }
    window.CircuitEditor = {
        openNew: () => open(null, null),
        openEdit: async (key, data) => {
            try { const snap = await window.pitFirebaseDb.ref(`circuits/${key}`).once('value'); open(key, snap.val() || data); }
            catch (error) { alert('Could not load circuit: ' + error.message); }
        },
        deleteCircuit: async key => {
            if (!confirm('Delete this circuit permanently?')) return;
            try { await window.pitFirebaseDb.ref(`circuits/${key}`).remove(); }
            catch (error) { alert('Could not delete circuit: ' + error.message); }
        }
    };
})();