(function () {
    const defaultWidth = 5;
    let map, layerGroup, dragLayer, centerlineLayer, circuitKey = null, circuitName = '', stage = 'FINISH', finish = null;
    let originalMetadata = {};
    let csvImport = null, csvPreviewLayer = null;
    let sectors = [], pitIn = null, pitOut = null, paddock = [], centerline = [], pendingFinish = null, pendingCursor = null, selectedGate = null;
    let trackLeft = 4.5, trackRight = 4.5;
    const $ = id => document.getElementById(id);

    function ensurePanel() {
        if ($('circuit-editor-modal')) return;
        const modal = document.createElement('div');
        modal.id = 'circuit-editor-modal';
        modal.className = 'hidden fixed inset-0 z-[2000] bg-slate-950/90 p-3 md:p-8';
        modal.innerHTML = `<div class="mx-auto flex h-full max-w-7xl flex-col overflow-hidden rounded-xl border border-slate-700 bg-slate-800 shadow-2xl">
          <div class="flex flex-wrap items-center justify-between gap-3 border-b border-slate-700 p-4"><div><h2 class="text-lg font-bold text-sky-400">Circuit Editor</h2><p id="circuit-editor-status" class="text-sm font-semibold text-emerald-300" aria-live="polite">Step 1: Click on track to place line</p></div><div class="flex flex-1 flex-wrap justify-end gap-2"><div class="relative flex min-w-[240px] flex-1 gap-2"><input id="circuit-search" type="search" placeholder="Search track or town (e.g. Cardedeu)..." class="min-w-0 flex-1 rounded border border-slate-600 bg-slate-900 px-3 py-2 text-sm text-white"><button id="circuit-search-button" class="rounded bg-sky-700 px-3 py-2 text-xs font-bold">SEARCH</button><div id="circuit-search-results" class="absolute left-0 right-0 top-full z-[2100] mt-1 hidden max-h-60 overflow-y-auto rounded border border-slate-600 bg-slate-900 shadow-xl"></div></div><button id="circuit-close" class="rounded bg-slate-700 px-3 py-2 text-sm font-bold">CLOSE</button></div></div>
          <div class="grid" style="grid-template-columns: 320px 1fr; height: calc(85vh - 56px); overflow: hidden;"><aside class="space-y-3 overflow-y-auto border-r border-slate-700 p-4">
            <label class="block text-xs font-bold uppercase text-slate-400">Circuit Name<input id="circuit-name" class="mt-1 w-full rounded border border-slate-600 bg-slate-900 px-3 py-2 text-sm text-white"></label>
            <label id="admin-official-row" class="hidden flex items-center gap-2 rounded border border-amber-500/30 bg-amber-500/5 p-2 text-xs font-semibold text-amber-200"><input id="circuit-official-checkbox" type="checkbox" class="h-4 w-4 rounded border-slate-600 bg-slate-900 text-amber-500">Official Circuit (Verified &amp; Protected)</label>
            <div class="grid grid-cols-2 gap-2"><label class="text-xs text-slate-400">Left width (m)<input id="width-left" type="number" min="0.1" step="0.5" value="5" class="mt-1 w-full rounded bg-slate-900 p-2 text-white"></label><label class="text-xs text-slate-400">Right width (m)<input id="width-right" type="number" min="0.1" step="0.5" value="5" class="mt-1 w-full rounded bg-slate-900 p-2 text-white"></label></div>
            <label class="block text-xs text-slate-400">Edit direction of<select id="heading-gate" class="mt-1 w-full rounded bg-slate-900 p-2 text-white"><option value="FINISH">FINISH</option></select></label>
            <div class="grid grid-cols-[1fr_auto_auto] items-end gap-2"><label class="text-xs text-slate-400">Heading (°)<input id="heading-value" type="number" min="0" max="359.9" step="0.1" value="0" class="mt-1 w-full rounded bg-slate-900 p-2 font-mono text-white"></label><button id="heading-apply" class="rounded bg-emerald-700 p-2 text-xs font-bold">SET DIRECTION</button><button id="gate-delete" class="rounded border border-red-800 bg-red-950/70 p-2 text-xs font-bold text-red-300">DELETE SELECTED</button></div>
            <div class="grid grid-cols-2 gap-2"><button data-stage="FINISH" class="stage-btn rounded bg-sky-700 p-2 text-xs font-bold">FINISH</button><button data-stage="SECTOR" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">ADD SECTOR</button><button data-stage="PIT IN" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">PIT IN</button><button data-stage="PIT OUT" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">PIT OUT</button><button data-stage="PADDOCK" class="stage-btn rounded bg-slate-700 p-2 text-xs font-bold">PADDOCK</button><button id="paddock-finish" class="rounded bg-slate-700 p-2 text-xs font-bold">FINISH PADDOCK</button><button id="paddock-clear" class="col-span-2 rounded border border-red-900 bg-red-950/50 p-2 text-xs font-bold text-red-300">CLEAR PADDOCK</button><button data-stage="CENTERLINE" class="stage-btn rounded bg-cyan-700 p-2 text-xs font-bold">CENTERLINE</button><button id="centerline-finish" class="rounded bg-slate-700 p-2 text-xs font-bold">CLOSE LOOP</button><button id="centerline-clear" class="col-span-2 rounded border border-red-900 bg-red-950/50 p-2 text-xs font-bold text-red-300">CLEAR CENTERLINE</button></div>
            <div class="grid grid-cols-2 gap-2"><label class="text-xs text-slate-400">Track Left (m)<input id="track-left" type="number" min="0.1" step="0.5" value="4.5" class="mt-1 w-full rounded bg-slate-900 p-2 text-white"></label><label class="text-xs text-slate-400">Track Right (m)<input id="track-right" type="number" min="0.1" step="0.5" value="4.5" class="mt-1 w-full rounded bg-slate-900 p-2 text-white"></label></div>
            <details open><summary class="cursor-pointer text-xs font-bold uppercase tracking-wide text-slate-400">Centerline Nodes</summary><div id="centerline-list" class="mt-1 space-y-1"></div></details>
            <div><h3 class="text-xs font-bold uppercase tracking-wide text-slate-400">Created Elements</h3><div id="gate-list" class="mt-1 space-y-1"></div></div>
            <p class="text-xs leading-relaxed text-slate-400">Place FINISH, then click again to set its heading. Add sectors and optional pit gates. For PADDOCK, click polygon corners then finish.</p>
            <div class="grid grid-cols-2 gap-2"><button id="circuit-import" class="rounded bg-slate-700 p-2 text-xs font-bold">IMPORT JSON</button><button id="circuit-export" class="rounded bg-slate-700 p-2 text-xs font-bold">EXPORT JSON</button><button id="circuit-save" class="col-span-2 rounded bg-emerald-700 p-2 text-xs font-bold">SAVE CIRCUIT</button></div>
            <input id="circuit-file" type="file" accept=".json,application/json" class="hidden">
            <div id="csv-admin-row" class="hidden space-y-2 rounded border border-amber-500/30 bg-amber-500/5 p-2">
              <p class="text-xs font-bold uppercase tracking-wide text-amber-300">Telemetry CSV (Admin)</p>
              <button id="csv-import-button" type="button" class="w-full rounded bg-amber-700 p-2 text-xs font-bold">IMPORT TELEMETRY CSV (ADMIN)</button>
              <input id="csv-file" type="file" accept=".csv,text/csv" class="hidden">
              <p id="csv-import-status" class="text-[11px] leading-relaxed text-slate-300" aria-live="polite">No CSV loaded.</p>
              <button id="csv-apply-button" type="button" class="w-full rounded bg-amber-600 p-2 text-xs font-bold disabled:opacity-40" disabled>APPLY AS OFFICIAL CENTERLINE</button>
            </div>
          </aside><div id="circuit-map" style="width: 100%; height: 100%; position: relative; overflow: hidden;"></div></div>
        </div>`;
        document.body.appendChild(modal);
        $('circuit-close').onclick = close;
        $('circuit-save').onclick = save;
        $('circuit-export').onclick = exportJson;
        $('circuit-import').onclick = () => $('circuit-file').click();
        $('circuit-file').onchange = importJson;
        $('csv-import-button').onclick = () => $('csv-file').click();
        $('csv-file').onchange = importTelemetryCsv;
        $('csv-apply-button').onclick = applyCsvCenterline;
        $('paddock-finish').onclick = finishPaddock;
        $('paddock-clear').onclick = () => { paddock = []; draw(); };
        $('centerline-finish').onclick = finishCenterline;
        $('centerline-clear').onclick = () => { centerline = []; draw(); };
        ['track-left', 'track-right'].forEach(id => $(id).addEventListener('input', () => {
            trackLeft = validTrackWidth('track-left', 4.5); trackRight = validTrackWidth('track-right', 4.5); draw();
        }));
        $('gate-delete').onclick = deleteSelectedGate;
        $('heading-gate').onchange = syncHeading;
        ['width-left', 'width-right'].forEach(id => {
            $(id).addEventListener('change', applyWidths);
            $(id).addEventListener('blur', applyWidths);
            $(id).addEventListener('keydown', event => { if (event.key === 'Enter') { event.preventDefault(); applyWidths(); } });
        });
        $('heading-value').addEventListener('change', () => applyHeading(false));
        $('heading-value').addEventListener('blur', () => applyHeading(false));
        $('heading-value').addEventListener('keydown', event => { if (event.key === 'Enter') { event.preventDefault(); applyHeading(false); } });
        $('heading-apply').onclick = () => applyHeading(true);
        $('circuit-search-button').onclick = searchLocations;
        $('circuit-search').addEventListener('keydown', event => { if (event.key === 'Enter') { event.preventDefault(); searchLocations(); } });
        document.querySelectorAll('.stage-btn').forEach(button => button.onclick = () => setStage(button.dataset.stage));
        document.addEventListener('keydown', event => {
            if (event.key !== 'Delete' || $('circuit-editor-modal')?.classList.contains('hidden')) return;
            if (event.target instanceof HTMLInputElement || event.target instanceof HTMLTextAreaElement || event.target?.isContentEditable) return;
            event.preventDefault(); deleteSelectedGate();
        });
    }

    function open(key, data) {
        ensurePanel();
        circuitKey = key || null;
        const demoSource = data && typeof data.demo === 'object' && data.demo ? data.demo : (data || {});
        const previousBest = Number(demoSource.bestOverallLapMs);
        originalMetadata = data ? {
            ownerUid: data.ownerUid || null,
            ownerEmail: data.ownerEmail || null,
            official: data.official === true,
            hasRealDemo: demoSource.hasRealDemo === true,
            demoUpdatedAt: Number(demoSource.demoUpdatedAt) || 0,
            bestOverallLapMs: Number.isFinite(previousBest) && previousBest > 0 ? previousBest : null
        } : {};
        reset();
        if (data) {
            circuitName = data.name || '';
            try { readCircuit(typeof data.geojson === 'string' ? JSON.parse(data.geojson) : data.geojson); } catch (error) { alert('Unable to read circuit geometry: ' + error.message); }
        }
        $('circuit-name').value = circuitName;
        const adminRow = $('admin-official-row');
        if (adminRow) adminRow.classList.toggle('hidden', window.isPitAdmin !== true);
        const csvRow = $('csv-admin-row');
        if (csvRow) csvRow.classList.toggle('hidden', window.isPitAdmin !== true);
        const officialCheckbox = $('circuit-official-checkbox');
        if (officialCheckbox) officialCheckbox.checked = data?.official === true;
        const modal = $('circuit-editor-modal');
        modal.classList.remove('hidden');
        requestAnimationFrame(() => {
            if (!map) {
                map = L.map('circuit-map').setView([41.65, 2.05], 9);
                L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}', { maxNativeZoom: 18, maxZoom: 20, attribution: 'Tiles &copy; Esri' }).addTo(map);
                layerGroup = L.layerGroup().addTo(map);
                dragLayer = L.layerGroup().addTo(map);
                map.on('click', onMapClick);
                centerlineLayer = L.layerGroup().addTo(map);
                csvPreviewLayer = L.layerGroup().addTo(map);
                map.on('mousemove', event => {
                    if (!pendingFinish || map.distance(pendingFinish, event.latlng) <= 1) return;
                    pendingCursor = event.latlng;
                    draw();
                });
            }
            setTimeout(() => {
            map.invalidateSize(true);
            if (key && data) fitCircuitView();
            draw();
            }, 60);
        });
        setStage('FINISH');
    }
    function reset() { finish = null; sectors = []; pitIn = null; pitOut = null; paddock = []; centerline = []; trackLeft = 4.5; trackRight = 4.5; if ($('track-left')) $('track-left').value = '4.5'; if ($('track-right')) $('track-right').value = '4.5'; pendingFinish = null; pendingCursor = null; selectedGate = 'FINISH'; clearCsvImport(); }
    function close() { $('circuit-editor-modal').classList.add('hidden'); }
    function setStage(next) { stage = next; pendingFinish = null; pendingCursor = null; $('circuit-editor-status').textContent = next === 'PADDOCK' ? 'Click map corners to draw paddock, then finish polygon.' : next === 'CENTERLINE' ? 'Click the map to add centerline points. Drag and zoom freely between clicks.' : next === 'FINISH' || next === 'SECTOR' || next === 'PIT IN' || next === 'PIT OUT' ? 'Step 1: Click on track to place line' : `Click on the map to place ${next}.`; draw(); }
    function validTrackWidth(id, fallback) { const value = Number($(id)?.value); return Number.isFinite(value) && value > 0 ? value : fallback; }
    function toLatLng(pt) {
        if (!pt) return null;
        const lat = Number(Array.isArray(pt) ? pt[0] : pt.lat);
        const lon = Number(Array.isArray(pt) ? pt[1] : (pt.lon ?? pt.lng));
        return Number.isFinite(lat) && Number.isFinite(lon) ? [lat, lon] : null;
    }
    function point(latlng, heading) {
        const coords = toLatLng(latlng);
        if (!coords) return null;
        const width = id => { const value = Number($(id).value); return Number.isFinite(value) && value > 0 ? value : defaultWidth; };
        return { lat: coords[0], lon: coords[1], rumbo: Number.isFinite(heading) ? heading : 0, anchoIzq: width('width-left'), anchoDer: width('width-right') };
    }
    function bearingDeg(a, b) {
        const start = toLatLng(a), end = toLatLng(b);
        if (!start || !end || (start[0] === end[0] && start[1] === end[1])) return 0;
        const rad = Math.PI / 180, lat1 = start[0] * rad, lat2 = end[0] * rad;
        const dLon = (end[1] - start[1]) * rad;
        const y = Math.sin(dLon) * Math.cos(lat2);
        const x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon);
        const bearing = (Math.atan2(y, x) / rad + 360) % 360;
        return Number.isFinite(bearing) ? bearing : 0;
    }
    function offsetPoint(pt, bearing, distance) {
        const coords = toLatLng(pt);
        if (!coords || !Number.isFinite(bearing) || !Number.isFinite(distance)) return null;
        const radius = 6378137, rad = Math.PI / 180, angular = distance / radius;
        const lat1 = coords[0] * rad, lon1 = coords[1] * rad, brng = bearing * rad;
        const lat2 = Math.asin(Math.sin(lat1) * Math.cos(angular) + Math.cos(lat1) * Math.sin(angular) * Math.cos(brng));
        const lon2 = lon1 + Math.atan2(Math.sin(brng) * Math.sin(angular) * Math.cos(lat1), Math.cos(angular) - Math.sin(lat1) * Math.sin(lat2));
        const result = { lat: lat2 / rad, lon: ((lon2 / rad + 540) % 360) - 180 };
        return toLatLng(result) ? result : null;
    }
    function onMapClick(event) {
        if (stage === 'CENTERLINE') {
            addCenterlinePoint(event.latlng); return;
        }
        if (stage === 'PADDOCK') { const coords = toLatLng(event.latlng); if (coords) paddock.push(coords); draw(); return; }
        if (pendingFinish) {
            if (map.distance(pendingFinish, event.latlng) <= 1) return;
            const heading = bearingDeg(pendingFinish, event.latlng);
            const gate = point(pendingFinish, heading);
            if (!gate) { pendingFinish = null; pendingCursor = null; draw(); return; }
            if (stage === 'FINISH') finish = gate;
            else if (stage === 'SECTOR') sectors.push(gate);
            else if (stage === 'PIT IN') pitIn = gate;
            else if (stage === 'PIT OUT') pitOut = gate;
            pendingFinish = null; pendingCursor = null; selectedGate = gateId(gate); stage = 'IDLE'; refreshGateChoices(); draw();
            $('circuit-editor-status').textContent = 'Direction set. Choose another gate type or adjust Heading (°).';
            return;
        }
        if (['FINISH', 'SECTOR', 'PIT IN', 'PIT OUT'].includes(stage)) { const coords = toLatLng(event.latlng); if (!coords) return; pendingFinish = { lat: coords[0], lon: coords[1] }; pendingCursor = null; $('circuit-editor-status').textContent = 'Step 2: Click ahead in driving direction'; draw(); }
    }
    function addCenterlinePoint(latlng) {
        const coords = toLatLng(latlng);
        if (!coords || (centerline.length && map.distance(centerline[centerline.length - 1], coords) < 0.5)) return;
        centerline.push(coords); draw();
    }
    function finishCenterline() {
        if (centerline.length < 2) { alert('Add at least two centerline points.'); return; }
        const first = centerline[0], last = centerline[centerline.length - 1];
        if (map.distance(first, last) > 0.5) centerline.push(first.slice());
        stage = 'IDLE';
        $('circuit-editor-status').textContent = 'Centerline finished. Choose another tool or save the circuit.';
        draw();
    }
    function gateId(p) { return p === finish ? 'FINISH' : p === pitIn ? 'PIT IN' : p === pitOut ? 'PIT OUT' : `S${sectors.indexOf(p) + 1}`; }
    function gateEntries() { return [['FINISH', finish], ...sectors.map((p, i) => [`S${i + 1}`, p]), ['PIT IN', pitIn], ['PIT OUT', pitOut]].filter(entry => entry[1]); }
    function refreshGateChoices() {
        const select = $('heading-gate'); if (!select) return;
        select.innerHTML = '';
        gateEntries().forEach(([id]) => { const option = document.createElement('option'); option.value = id; option.textContent = id; select.appendChild(option); });
        if (!gateEntries().some(([id]) => id === selectedGate)) selectedGate = gateEntries()[0]?.[0] || 'FINISH';
        select.value = selectedGate; syncHeading();
    }
    function selectedPoint() { return gateEntries().find(([id]) => id === $('heading-gate')?.value)?.[1]; }
    function syncHeading() {
        const p = selectedPoint();
        if (!p) return;
        $('heading-value').value = Number(p.rumbo || 0).toFixed(1);
        $('width-left').value = Number(p.anchoIzq || defaultWidth);
        $('width-right').value = Number(p.anchoDer || defaultWidth);
    }
    function applyHeading(announce) {
        const p = selectedPoint(), value = Number($('heading-value').value);
        if (!p || !Number.isFinite(value)) return;
        p.rumbo = (value % 360 + 360) % 360;
        if (announce) $('circuit-editor-status').textContent = `Direction set to ${p.rumbo.toFixed(1)}°.`;
        draw();
    }
    function applyWidths() {
        const p = selectedPoint();
        if (!p) return;
        const left = Number($('width-left').value), right = Number($('width-right').value);
        if (Number.isFinite(left) && left > 0) p.anchoIzq = left;
        if (Number.isFinite(right) && right > 0) p.anchoDer = right;
        draw();
    }
    async function searchLocations() {
        const query = $('circuit-search').value.trim(), results = $('circuit-search-results');
        results.innerHTML = '';
        if (!query) { results.classList.add('hidden'); return; }
        results.classList.remove('hidden');
        const loading = document.createElement('div'); loading.className = 'px-3 py-2 text-sm text-slate-400'; loading.textContent = 'Searching...'; results.appendChild(loading);
        try {
            const response = await fetch(`https://nominatim.openstreetmap.org/search?format=json&limit=5&q=${encodeURIComponent(query)}`, { headers: { Accept: 'application/json' } });
            if (!response.ok) throw new Error('Location search failed.');
            const locations = await response.json();
            results.innerHTML = '';
            if (!locations.length) { results.textContent = 'No locations found.'; return; }
            locations.forEach(location => {
                const button = document.createElement('button'); button.type = 'button';
                button.className = 'block w-full border-b border-slate-700 px-3 py-2 text-left text-sm text-white hover:bg-slate-800';
                button.textContent = location.display_name;
                button.onclick = () => { map.setView([Number(location.lat), Number(location.lon)], 17); results.classList.add('hidden'); results.innerHTML = ''; };
                results.appendChild(button);
            });
        } catch (error) { results.textContent = error.message || 'Location search failed.'; }
    }
    function selectGate(id) {
        selectedGate = id;
        const select = $('heading-gate');
        if (select) select.value = id;
        syncHeading();
        draw();
    }
    function deleteSelectedGate() {
        const id = $('heading-gate')?.value || selectedGate;
        if (id === 'FINISH') finish = null;
        else if (id === 'PIT IN') pitIn = null;
        else if (id === 'PIT OUT') pitOut = null;
        else if (/^S\d+$/.test(id || '')) sectors.splice(Number(id.slice(1)) - 1, 1);
        else return;
        selectedGate = gateEntries()[0]?.[0] || 'FINISH';
        refreshGateChoices(); draw();
    }
    function drawGate(p, label, color, id = null) {
        if (!p) return;
        const centerCoords = toLatLng(p);
        if (!centerCoords) return;
        const lat = centerCoords[0], lon = centerCoords[1];
        const rumbo = Number.isFinite(Number(p.rumbo)) ? Number(p.rumbo) : 0;
        const anchoIzq = Number.isFinite(Number(p.anchoIzq)) ? Number(p.anchoIzq) : defaultWidth;
        const anchoDer = Number.isFinite(Number(p.anchoDer)) ? Number(p.anchoDer) : defaultWidth;
        const leftEnd = offsetPoint(p, rumbo - 90, anchoIzq), rightEnd = offsetPoint(p, rumbo + 90, anchoDer);
        const ends = [toLatLng(leftEnd), toLatLng(rightEnd)];
        if (ends.every(Boolean)) {
            if (label === 'FINISH') {
                L.polyline(ends, { color: '#000000', weight: 9, opacity: 1 }).addTo(layerGroup);
                L.polyline(ends, { color: '#ffffff', weight: 6, opacity: 1, dashArray: '8 8' }).addTo(layerGroup);
            } else L.polyline(ends, { color, weight: 4, opacity: 0.95 }).addTo(layerGroup);
        }
        const tip = toLatLng(offsetPoint(p, rumbo, 18));
        if (tip) L.polyline([centerCoords, tip], { color, weight: 2, opacity: 1 }).addTo(layerGroup);
        const selected = id && id === selectedGate;
        const markerColor = selected ? '#ffffff' : color;
        const arrow = `<svg width="10" height="10" viewBox="0 0 10 10" style="transform:rotate(${rumbo}deg)"><path d="M5 0 L10 10 L5 7 L0 10 Z" fill="${color}"/></svg>`;
        const arrowPoint = offsetPoint(p, rumbo, 18);
        if (arrowPoint) L.marker(toLatLng(arrowPoint), { interactive: false, icon: L.divIcon({ className: '', html: arrow, iconSize: [10, 10], iconAnchor: [5, 5] }) }).addTo(layerGroup);
        const markerCoords = toLatLng([lat, lon]);
        if (markerCoords) {
            const badgeText = label === 'FINISH' ? 'M' : label.replace('PIT ', '');
            const marker = L.marker(markerCoords, { draggable: Boolean(id), autoPan: false, icon: L.divIcon({ className: '', html: `<div style="box-sizing:border-box;width:24px;height:24px;border:2px solid ${markerColor};border-radius:50%;background:#0B0D10;color:${markerColor};display:flex;align-items:center;justify-content:center;font:700 9px monospace">${badgeText}</div>`, iconSize: [24, 24], iconAnchor: [12, 12] }) }).bindTooltip(label).addTo(layerGroup);
            if (id) {
                marker.on('click', event => { L.DomEvent.stopPropagation(event); selectGate(id); });
                marker.on('drag', event => {
                    p.lat = event.latlng.lat; p.lon = event.latlng.lng;
                    dragLayer.clearLayers();
                    const mainLayer = layerGroup;
                    layerGroup = dragLayer; drawGate(p, label, color); layerGroup = mainLayer;
                });
                marker.on('dragend', event => {
                    p.lat = event.target.getLatLng().lat; p.lon = event.target.getLatLng().lng;
                    selectGate(id); draw();
                });
            }
        }
    }
    function draw() {
        if (!map || !map._loaded || !layerGroup) return;
        layerGroup.clearLayers();
        centerlineLayer.clearLayers();
        refreshGateChoices();
        drawGate(finish, 'FINISH', '#C6F432', 'FINISH');
        drawCenterline();
        const sectorColors = ['#F5A524', '#22C55E', '#E879F9', '#FB7185'];
        sectors.forEach((p, i) => drawGate(p, 'S' + (i + 1), sectorColors[Math.min(i, sectorColors.length - 1)], 'S' + (i + 1)));
        drawGate(pitIn, 'PIT IN', '#38BDF8', 'PIT IN'); drawGate(pitOut, 'PIT OUT', '#38BDF8', 'PIT OUT');
        renderGateList();
        renderCenterlineList();
        if (pendingFinish) {
            const cursor = pendingCursor;
            const startCoords = toLatLng(pendingFinish), cursorCoords = toLatLng(cursor);
            if (startCoords && cursorCoords && map.distance(pendingFinish, cursor) > 1) {
                L.polyline([startCoords, cursorCoords], { color: '#fff', weight: 4, dashArray: '8 6' }).addTo(layerGroup);
                const angle = bearingDeg(pendingFinish, cursor);
                drawGate(point(pendingFinish, angle), 'Preview direction', '#22c55e');
            } else L.marker(startCoords, { icon: L.divIcon({ className: '', html: '<div style="width:12px;height:12px;border:3px solid white;border-radius:50%;background:#0ea5e9"></div>', iconSize: [12, 12], iconAnchor: [6, 6] }) }).bindTooltip('Pending').addTo(layerGroup);
        }
        const validPaddock = paddock.filter(pair => Array.isArray(pair) && pair.length >= 2 && Number.isFinite(Number(pair[0])) && Number.isFinite(Number(pair[1]))).map(pair => [Number(pair[0]), Number(pair[1])]);
        const paddockCoords = validPaddock.map(toLatLng).filter(Boolean);
        if (paddockCoords.length >= 3) L.polygon(paddockCoords, { color: '#a78bfa', fillOpacity: 0.2, interactive: false }).addTo(layerGroup);
        paddock.forEach((vertex, index) => {
            const coords = toLatLng(vertex);
            if (!coords) return;
            const marker = L.marker(coords, { draggable: true, autoPan: false, icon: L.divIcon({ className: '', html: '<div style="width:10px;height:10px;border:2px solid white;border-radius:2px;background:#a78bfa"></div>', iconSize: [10, 10], iconAnchor: [5, 5] }) }).addTo(layerGroup);
            marker.on('click', event => L.DomEvent.stopPropagation(event));
            marker.on('drag', event => {
                paddock[index] = [event.latlng.lat, event.latlng.lng];
                dragLayer.clearLayers();
                if (paddock.length >= 3) L.polygon(paddock.map(toLatLng).filter(Boolean), { color: '#a78bfa', fillOpacity: 0.2, interactive: false }).addTo(dragLayer);
            });
            marker.on('dragend', event => { paddock[index] = [event.target.getLatLng().lat, event.target.getLatLng().lng]; draw(); });
        });
    }
    function drawCenterline() {
        const coords = centerline.map(toLatLng);
        if (coords.length >= 2) {
            const bearings = coords.map((p, i) => bearingDeg(coords[Math.max(0, i - 1)], coords[Math.min(coords.length - 1, i + 1)]));
            const left = coords.map((p, i) => toLatLng(offsetPoint(p, bearings[i] - 90, trackLeft))).filter(Boolean);
            const right = coords.map((p, i) => toLatLng(offsetPoint(p, bearings[i] + 90, trackRight))).filter(Boolean);
            L.polyline(left, { color: '#EF4444', weight: 2.5, interactive: false }).addTo(centerlineLayer);
            L.polyline(coords, { color: '#F8FAFC', weight: 2, dashArray: '6, 6', interactive: false }).addTo(centerlineLayer);
            L.polyline(right, { color: '#38BDF8', weight: 2.5, interactive: false }).addTo(centerlineLayer);
        }
        coords.forEach((position, index) => {
            if (!position) return;
            const marker = L.circleMarker(position, { radius: 7, color: '#F8FAFC', weight: 2, fillColor: '#0F172A', fillOpacity: 1, draggable: false }).addTo(centerlineLayer);
            marker.bindTooltip(String(index + 1), { permanent: true, direction: 'center', className: 'font-mono text-xs' });
            marker.on('click', event => L.DomEvent.stopPropagation(event));
            marker.on('add', () => {
                const el = marker.getElement();
                if (!el) return;
                el.style.cursor = 'move';
                el.addEventListener('pointerdown', event => {
                    event.stopPropagation(); event.preventDefault();
                    map.dragging.disable();
                    const move = e => {
                        const point = map.mouseEventToLatLng(e);
                        centerline[index] = [point.lat, point.lng];
                        draw();
                    };
                    const end = () => { document.removeEventListener('pointermove', move); document.removeEventListener('pointerup', end); map.dragging.enable(); };
                    document.addEventListener('pointermove', move); document.addEventListener('pointerup', end, { once: true });
                });
            });
        });
    }
    function renderCenterlineList() {
        const list = $('centerline-list'); if (!list) return;
        list.innerHTML = '';
        centerline.forEach((coords, index) => {
            const row = document.createElement('div'); row.className = 'flex items-center justify-between rounded bg-slate-900 px-2 py-1 text-xs text-slate-300';
            const label = document.createElement('span'); label.className = 'font-mono font-bold'; label.textContent = `C${index + 1}`;
            const actions = document.createElement('div'); actions.className = 'flex gap-1';
            const button = (text, title, action, disabled = false) => { const el = document.createElement('button'); el.type = 'button'; el.textContent = text; el.title = title; el.disabled = disabled; el.className = 'px-1 font-bold text-sky-300 disabled:opacity-30'; el.onclick = action; return el; };
            actions.append(button('↑', 'Move Up', () => { [centerline[index - 1], centerline[index]] = [centerline[index], centerline[index - 1]]; draw(); }, index === 0));
            actions.append(button('↓', 'Move Down', () => { [centerline[index], centerline[index + 1]] = [centerline[index + 1], centerline[index]]; draw(); }, index === centerline.length - 1));
            actions.append(button('+', 'Insert midpoint after this node', () => {
                const next = centerline[index + 1]; if (!next) return;
                centerline.splice(index + 1, 0, [(coords[0] + next[0]) / 2, (coords[1] + next[1]) / 2]); draw();
            }, index === centerline.length - 1));
            actions.append(button('×', 'Delete node', () => { centerline.splice(index, 1); draw(); }));
            row.append(label, actions); list.appendChild(row);
        });
    }
    function renderGateList() {
        const list = $('gate-list'); if (!list) return;
        list.innerHTML = '';
        const entries = gateEntries();
        if (!entries.length) list.innerHTML = '<p class="text-xs text-slate-500">No gates created.</p>';
        entries.forEach(([id]) => {
            const row = document.createElement('div');
            row.className = `flex items-center justify-between rounded px-2 py-1 text-xs ${id === selectedGate ? 'bg-slate-700 text-white' : 'bg-slate-900 text-slate-300'}`;
            const select = document.createElement('button'); select.type = 'button'; select.className = 'flex-1 text-left font-mono font-bold'; select.textContent = id; select.onclick = () => selectGate(id);
            const remove = document.createElement('button'); remove.type = 'button'; remove.className = 'px-2 font-bold text-red-400 hover:text-red-200'; remove.textContent = '×'; remove.setAttribute('aria-label', `Delete ${id}`); remove.onclick = () => { selectGate(id); deleteSelectedGate(); };
            row.append(select, remove); list.appendChild(row);
        });
        if (paddock.length) {
            const row = document.createElement('div');
            row.className = 'flex items-center justify-between rounded bg-slate-900 px-2 py-1 text-xs text-slate-300';
            const name = document.createElement('span'); name.className = 'font-mono font-bold'; name.textContent = 'PADDOCK';
            const clear = document.createElement('button'); clear.type = 'button'; clear.className = 'px-2 font-bold text-red-400 hover:text-red-200'; clear.textContent = '×'; clear.setAttribute('aria-label', 'Clear PADDOCK'); clear.onclick = () => { paddock = []; draw(); };
            row.append(name, clear); list.appendChild(row);
        }
    }
    function fitCircuitView() {
        const locations = [finish, ...sectors, pitIn, pitOut].map(toLatLng).filter(Boolean)
            .concat(paddock.map(toLatLng).filter(Boolean), centerline.map(toLatLng).filter(Boolean));
        if (locations.length) map.fitBounds(L.latLngBounds(locations).pad(0.2), { maxZoom: 17, animate: false });
    }
    function finishPaddock() { if (paddock.length < 3) { alert('Add at least three paddock corners.'); return; } setStage('SECTOR'); draw(); }
    function circuitJson() {
        if (!finish) throw new Error('Place the FINISH gate and set its heading first.');
        const result = { nombre: $('circuit-name').value.trim(), meta: finish, sectores: sectors };
        if (!result.nombre) throw new Error('Enter a circuit name.');
        if (pitIn) result.boxesEntrada = pitIn;
        if (pitOut) result.boxesSalida = pitOut;
        if (paddock.length >= 3) result.paddock = paddock;
        if (centerline.length) { result.centerline = centerline; result.centerlineAuto = false; }
        return result;
    }
    function readCircuit(data) {
        if (!data || !data.meta || !Array.isArray(data.sectores)) throw new Error('JSON must contain meta and sectores.');
        circuitName = data.nombre || circuitName;
        finish = data.meta; sectors = data.sectores; pitIn = data.boxesEntrada || null; pitOut = data.boxesSalida || null;
        paddock = Array.isArray(data.paddock) ? data.paddock : [];
        centerline = Array.isArray(data.centerline) ? data.centerline.map(toLatLng).filter(Boolean) : [];
    }
    function slugifyKey(name) {
        return name.trim().toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');
    }
    function hash32(value) {
        let hash = 0;
        for (let i = 0; i < value.length; i++) hash = (Math.imul(hash, 31) + value.charCodeAt(i)) | 0;
        return String(hash);
    }
    function clearCsvImport() {
        csvImport = null;
        if (csvPreviewLayer) csvPreviewLayer.clearLayers();
        if ($('csv-import-status')) $('csv-import-status').textContent = 'No CSV loaded.';
        if ($('csv-apply-button')) $('csv-apply-button').disabled = true;
    }
    function formatLapMs(ms) {
        const total = Math.max(0, Math.round(Number(ms) || 0));
        const minutes = Math.floor(total / 60000);
        const seconds = (total % 60000) / 1000;
        return `${minutes}:${seconds.toFixed(3).padStart(6, '0')}`;
    }
    function renderCsvPreview(points) {
        if (!csvPreviewLayer) return;
        csvPreviewLayer.clearLayers();
        const coords = (points || []).map(toLatLng).filter(Boolean);
        if (coords.length < 2) return;
        L.polyline(coords, { color: '#FBBF24', weight: 4, opacity: 0.95, dashArray: '10 6', interactive: false }).addTo(csvPreviewLayer);
        L.circleMarker(coords[0], { radius: 6, color: '#FBBF24', weight: 2, fillColor: '#0F172A', fillOpacity: 1, interactive: false }).addTo(csvPreviewLayer);
    }
    function importTelemetryCsv(event) {
        const file = event.target.files && event.target.files[0];
        event.target.value = '';
        if (!file) return;
        if (typeof window.parseTelemetryCsvForCircuit !== 'function') { alert('Telemetry CSV importer is not available.'); return; }
        if (!finish) { alert('Place the FINISH gate before importing a telemetry CSV.'); return; }
        const reader = new FileReader();
        reader.onload = () => {
            try {
                const result = window.parseTelemetryCsvForCircuit(String(reader.result || ''), finish, { baseCenterline: centerline });
                csvImport = Object.assign({ fileName: file.name }, result);
                renderCsvPreview(result.refinedCenterline);
                const status = $('csv-import-status');
                if (status) status.textContent = `${file.name}: ${result.cleanLapCount} clean laps, best ${formatLapMs(result.bestLapMs)}. Amber preview ready.`;
                if ($('csv-apply-button')) $('csv-apply-button').disabled = false;
                const previewCoords = result.refinedCenterline.map(toLatLng).filter(Boolean);
                if (map && previewCoords.length >= 2) map.fitBounds(L.latLngBounds(previewCoords).pad(0.15), { maxZoom: 17, animate: false });
            } catch (error) {
                clearCsvImport();
                alert('Could not import telemetry CSV: ' + error.message);
            }
        };
        reader.onerror = () => alert('Could not read the selected CSV file.');
        reader.readAsText(file);
    }
    function applyCsvCenterline() {
        if (!csvImport || !Array.isArray(csvImport.refinedCenterline) || !csvImport.refinedCenterline.length) { alert('Import a telemetry CSV first.'); return; }
        centerline = csvImport.refinedCenterline.map(toLatLng).filter(Boolean);
        renderCsvPreview(csvImport.refinedCenterline);
        draw();
        const status = $('csv-import-status');
        if (status) status.textContent = `Official centerline applied (${centerline.length} nodes, ${csvImport.cleanLapCount} clean laps, best ${formatLapMs(csvImport.bestLapMs)}). Save the circuit to publish.`;
    }
    async function publishTelemetryArtifacts(key, updatedAt) {
        const db = window.pitFirebaseDb;
        const demoPayload = { updatedAt, hasRealDemo: true, points: csvImport.demoPoints || [] };
        const ghostPayload = {
            lapMs: Math.round(csvImport.bestLapMs),
            driver: window.currentUserEmail || 'Admin',
            car: 'PIT WALL',
            updatedAt,
            points: csvImport.ghostPoints || []
        };
        await Promise.all([
            db.ref(`circuit_demos/${key}`).set(demoPayload),
            db.ref(`circuit_ghosts/${key}`).set(ghostPayload)
        ]);
    }
    async function save() {
        try {
            if (!window.pitFirebaseDb || !firebase.auth().currentUser) throw new Error('Sign in before saving circuits.');
            const geometry = circuitJson();
            const ref = window.pitFirebaseDb.ref('circuits');
            const geojson = JSON.stringify(geometry);
            const isEditing = Boolean(circuitKey && Object.keys(originalMetadata).length);
            const key = circuitKey || slugifyKey(geometry.nombre);
            if (!key) throw new Error('Circuit name must contain letters or numbers to create a Firebase key.');
            const target = ref.child(key);
            circuitKey = target.key;
            const now = Date.now();
            const hasCsvDemo = Boolean(csvImport && window.isPitAdmin === true);
            const circuitData = {
                name: geometry.nombre,
                sectorCount: geometry.sectores.length,
                signature: hash32(geojson),
                updatedAt: now,
                geojson,
                ownerUid: isEditing ? originalMetadata.ownerUid : (window.currentUserUid || null),
                ownerEmail: isEditing ? originalMetadata.ownerEmail : (window.currentUserEmail || null),
                official: window.isPitAdmin === true ? Boolean($('circuit-official-checkbox')?.checked) : false
            };
            if (hasCsvDemo) {
                circuitData.hasRealDemo = true;
                circuitData.demoUpdatedAt = now;
                circuitData.bestOverallLapMs = Math.round(csvImport.bestLapMs);
            } else {
                if (originalMetadata.hasRealDemo) circuitData.hasRealDemo = true;
                if (originalMetadata.demoUpdatedAt) circuitData.demoUpdatedAt = originalMetadata.demoUpdatedAt;
                if (originalMetadata.bestOverallLapMs != null) circuitData.bestOverallLapMs = originalMetadata.bestOverallLapMs;
            }
            if (window.isPitAdmin !== true) circuitData.ownerUid = window.currentUserUid;
            await target.set(circuitData);
            if (hasCsvDemo) await publishTelemetryArtifacts(target.key || key, now);
            alert(hasCsvDemo ? 'Circuit saved with real demo telemetry.' : 'Circuit saved successfully.'); close();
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
        openClone: (key, data) => {
            const copy = Object.assign({}, data || {});
            copy.name = `${copy.name || key} (Copy)`;
            open(null, copy);
        },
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