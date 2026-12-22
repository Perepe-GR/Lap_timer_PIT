(function () {
    const canvas = document.getElementById('liveTrackCanvas');
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    const state = { circuit: null, slug: null, ref: null, data: null, cars: new Map(), selected: '', db: null, frame: 0 };
    const colors = { green: '#34d399', amber: '#fbbf24', slate: '#64748b', blue: '#38bdf8' };
    const slugify = value => String(value || '').trim().toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');
    const point = value => {
        if (!value) return null;
        const lat = Number(Array.isArray(value) ? value[0] : value.lat);
        const lon = Number(Array.isArray(value) ? value[1] : (value.lon ?? value.lng));
        return Number.isFinite(lat) && Number.isFinite(lon) && (lat !== 0 || lon !== 0) ? { lat, lon } : null;
    };
    const listPoints = values => Array.isArray(values) ? values.map(point).filter(Boolean) : [];
    function circuitGeometry(value) {
        if (typeof value === 'string') { try { value = JSON.parse(value); } catch (_) { return null; } }
        if (!value || typeof value !== 'object') return null;
        const line = listPoints(value.centerline);
        const finish = point(value.meta);
        const sectors = listPoints(value.sectores);
        const path = line.length >= 3 ? line : (finish ? [finish, ...sectors, finish] : []);
        return { path, finish, sectors, pitIn: point(value.boxesEntrada), pitOut: point(value.boxesSalida) };
    }
    function resize() {
        const rect = canvas.getBoundingClientRect(), ratio = window.devicePixelRatio || 1;
        const width = Math.max(1, Math.round(rect.width * ratio)), height = Math.max(1, Math.round(rect.height * ratio));
        if (canvas.width !== width || canvas.height !== height) { canvas.width = width; canvas.height = height; }
        ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
        return { width: rect.width, height: rect.height };
    }
    function project(pointValue, bounds, size) {
        const radians = Math.PI / 180, cos = Math.cos(bounds.lat * radians), earthRadius = 6371000;
        const x = (pointValue.lon - bounds.lon) * radians * cos * earthRadius;
        const y = (pointValue.lat - bounds.lat) * radians * earthRadius;
        return { x: size.width / 2 + x * bounds.scale, y: size.height / 2 - y * bounds.scale };
    }
    function boundsFor(points, size) {
        const lat0 = points.reduce((sum, p) => sum + p.lat, 0) / points.length;
        const cos = Math.max(0.01, Math.cos(lat0 * Math.PI / 180));
        const radians = Math.PI / 180, earthRadius = 6371000;
        const projected = points.map(p => ({ x: p.lon * radians * cos * earthRadius, y: p.lat * radians * earthRadius }));
        const minX = Math.min(...projected.map(p => p.x)), maxX = Math.max(...projected.map(p => p.x));
        const minY = Math.min(...projected.map(p => p.y)), maxY = Math.max(...projected.map(p => p.y));
        const spanX = maxX - minX, spanY = maxY - minY, pad = 28;
        const scaleX = spanX ? (size.width - pad * 2) / spanX : Infinity;
        const scaleY = spanY ? (size.height - pad * 2) / spanY : Infinity;
        return { lat: (minY + maxY) / (2 * radians * earthRadius), lon: (minX + maxX) / (2 * cos * radians * earthRadius), scale: Math.min(scaleX, scaleY) };
    }
    function gate(pointValue, label, color, bounds, size) {
        if (!pointValue) return;
        const p = project(pointValue, bounds, size), length = 9;
        ctx.strokeStyle = color; ctx.lineWidth = 3; ctx.beginPath(); ctx.moveTo(p.x - length, p.y); ctx.lineTo(p.x + length, p.y); ctx.stroke();
        ctx.fillStyle = color; ctx.font = 'bold 11px monospace'; ctx.fillText(label, p.x + 12, p.y - 6);
    }
    function draw() {
        state.frame = 0;
        const size = resize();
        ctx.fillStyle = '#0f172a'; ctx.fillRect(0, 0, size.width, size.height);
        const geo = state.circuit;
        if (!geo || geo.path.length < 2) { ctx.fillStyle = '#94a3b8'; ctx.font = '13px monospace'; ctx.fillText('Select a circuit with track geometry', 16, 28); return; }
        const activePoints = geo.path.concat(geo.sectors, [geo.finish, geo.pitIn, geo.pitOut].filter(Boolean));
        if (!activePoints.length) return;
        const bounds = boundsFor(activePoints, size);
        const path = geo.path.map(p => project(p, bounds, size));
        ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.strokeStyle = '#94a3b8'; ctx.lineWidth = 3;
        ctx.beginPath(); path.forEach((p, i) => i ? ctx.lineTo(p.x, p.y) : ctx.moveTo(p.x, p.y)); ctx.stroke();
        const a = path[0], b = path[1], angle = Math.atan2(b.y - a.y, b.x - a.x);
        ctx.fillStyle = '#e2e8f0'; ctx.beginPath(); ctx.moveTo(a.x + Math.cos(angle) * 13, a.y + Math.sin(angle) * 13); ctx.lineTo(a.x - Math.cos(angle) * 8 + Math.sin(angle) * 7, a.y - Math.sin(angle) * 8 - Math.cos(angle) * 7); ctx.lineTo(a.x - Math.cos(angle) * 8 - Math.sin(angle) * 7, a.y - Math.sin(angle) * 8 + Math.cos(angle) * 7); ctx.fill();
        gate(geo.finish, 'FINISH', colors.green, bounds, size);
        geo.sectors.forEach((p, i) => gate(p, `S${i + 1}`, colors.amber, bounds, size));
        if (geo.pitIn && geo.pitOut) {
            const p1 = project(geo.pitIn, bounds, size), p2 = project(geo.pitOut, bounds, size);
            ctx.strokeStyle = colors.blue; ctx.lineWidth = 5; ctx.beginPath(); ctx.moveTo(p1.x, p1.y); ctx.lineTo(p2.x, p2.y); ctx.stroke();
            ctx.fillStyle = colors.blue; ctx.font = 'bold 11px monospace'; ctx.fillText('PIT LANE', (p1.x + p2.x) / 2, (p1.y + p2.y) / 2 - 8);
        }
        const finishPoint = geo.finish && project(geo.finish, bounds, size);
        if (finishPoint) { ctx.strokeStyle = colors.green; ctx.lineWidth = 3; ctx.beginPath(); ctx.moveTo(finishPoint.x, finishPoint.y - 15); ctx.lineTo(finishPoint.x, finishPoint.y + 15); ctx.stroke(); }
        const occupied = [];
        state.cars.forEach(car => {
            if (!car.target) return;
            const elapsed = Math.min(1, (Date.now() - car.changed) / 900);
            const lat = car.from.lat + (car.target.lat - car.from.lat) * elapsed, lon = car.from.lon + (car.target.lon - car.from.lon) * elapsed;
            const p = project({ lat, lon }, bounds, size), stale = Date.now() - car.timestamp > 10000;
            const color = stale ? colors.slate : car.inPit ? colors.amber : colors.green;
            ctx.shadowColor = color; ctx.shadowBlur = 14; ctx.fillStyle = color; ctx.beginPath(); ctx.arc(p.x, p.y, 6, 0, Math.PI * 2); ctx.fill(); ctx.shadowBlur = 0;
            const label = `${car.car} · ${car.driver} · ${car.speed} km/h${!stale && car.inPit ? ' · PIT' : ''}`;
            let labelY = p.y - 13;
            while (occupied.some(item => Math.abs(item.x - p.x) < 125 && Math.abs(item.y - labelY) < 18)) labelY -= 18;
            occupied.push({ x: p.x, y: labelY });
            ctx.font = '12px monospace'; ctx.textAlign = 'center'; ctx.lineWidth = 4; ctx.strokeStyle = '#0f172a'; ctx.strokeText(label, p.x, labelY); ctx.fillStyle = color; ctx.fillText(label, p.x, labelY); ctx.textAlign = 'start';
        });
        if ([...state.cars.values()].some(car => car.target && Date.now() - car.changed < 900)) state.frame = requestAnimationFrame(draw);
    }
    function ensureLoop() { if (!state.frame) state.frame = requestAnimationFrame(draw); }
    function normalizeCircuit(value) {
        if (!value || typeof value !== 'string') return '';
        const normalized = slugify(value);
        return normalized;
    }
    function bindCircuit(db, slug) {
        if (slug === state.slug) { draw(); return; }
        if (state.ref) state.ref.off('value', state.listener);
        state.slug = slug; state.circuit = null; state.ref = null;
        if (slug) {
            state.ref = db.ref(`circuits/${slug}`);
            state.listener = snapshot => {
                const item = snapshot.val(); state.circuit = item ? circuitGeometry(item.geojson) : null;
                draw();
            };
            state.ref.on('value', state.listener);
        }
        draw();
    }
    function setupSelector() {
        const select = document.getElementById('liveTrackCircuitSelect');
        if (select && !select.dataset.bound) {
            select.dataset.bound = 'true'; select.onchange = () => { state.selected = select.value; bindCircuit(state.db, state.selected); };
        }
        const toggle = document.getElementById('liveTrackToggle');
        if (toggle && !toggle.dataset.bound) {
            toggle.dataset.bound = 'true'; toggle.onclick = () => {
                const area = document.getElementById('liveTrackContent'), hidden = area.classList.toggle('hidden');
                toggle.textContent = hidden ? 'Show' : 'Hide';
                if (!hidden) draw();
            };
        }
    }
    function update(liveData, db) {
        state.db = db; setupSelector();
        const entries = Object.entries(liveData || {}).filter(([, v]) => v && typeof v === 'object');
        const circuits = [...new Set(entries.map(([, v]) => normalizeCircuit(v.circuito)).filter(Boolean))];
        const select = document.getElementById('liveTrackCircuitSelect');
        if (select) {
            const prior = state.selected;
            select.innerHTML = '';
            circuits.forEach(slug => { const option = document.createElement('option'); option.value = slug; option.textContent = slug.replace(/_/g, ' '); select.appendChild(option); });
            state.selected = circuits.includes(prior) ? prior : (circuits[0] || '');
            select.value = state.selected;
            select.disabled = circuits.length === 0;
        }
        bindCircuit(db, state.selected);
        const now = Date.now(), current = new Set();
        entries.forEach(([id, value]) => {
            const slug = normalizeCircuit(value.circuito);
            if (state.selected && slug !== state.selected) return;
            const lat = Number(value.lat ?? value.latitude), lon = Number(value.lon ?? value.lng ?? value.longitude);
            if (!Number.isFinite(lat) || !Number.isFinite(lon)) return;
            current.add(id);
            const car = state.cars.get(id), target = { lat, lon };
            state.cars.set(id, { from: car?.target || target, target, changed: now, timestamp: Number(value.timestamp || value.t || now), car: value.car || value.carName || id, driver: value.driver || value.driverName || 'Driver', speed: Math.round(Number(value.kmh ?? value.speed ?? 0)), inPit: value.inPit === true });
        });
        state.cars.forEach((_, id) => { if (!current.has(id)) state.cars.delete(id); });
        draw(); ensureLoop();
    }
    window.addEventListener('resize', draw);
    window.LiveTrackMap = { update };
})();