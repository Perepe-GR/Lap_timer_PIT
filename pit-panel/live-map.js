(function () {
    const canvas = document.getElementById('liveTrackCanvas');
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    const state = { circuit: null, slug: null, ref: null, data: null, cars: new Map(), selected: '', db: null, frame: 0, viewport: null };
    const colors = { green: '#34d399', amber: '#fbbf24', slate: '#64748b', blue: '#38bdf8' };
    const slugify = value => String(value || '').trim().toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');
    const point = value => {
        if (!value) return null;
        const lat = Number(Array.isArray(value) ? value[0] : value.lat);
        const lon = Number(Array.isArray(value) ? value[1] : (value.lon ?? value.lng));
        const heading = Array.isArray(value) ? null : Number(value.headingDeg ?? value.rumbo);
        return Number.isFinite(lat) && Number.isFinite(lon) && (lat !== 0 || lon !== 0) ? { lat, lon, heading: Number.isFinite(heading) ? heading : null } : null;
    };
    const listPoints = values => Array.isArray(values) ? values.map(point).filter(Boolean) : [];
    function circuitGeometry(value) {
        if (typeof value === 'string') { try { value = JSON.parse(value); } catch (_) { return null; } }
        if (!value || typeof value !== 'object') return null;
        const line = listPoints(value.centerline);
        const finish = point(value.meta);
        const sectors = listPoints(value.sectores);
        const path = line.length >= 3 ? line : (finish ? [finish, ...sectors, finish] : []);
        const pitIn = point(value.boxesEntrada), pitOut = point(value.boxesSalida);
        const pitLane = listPoints(value.pitLane || value.pitLanePoints || value.pitLanePath);
        const pitPath = [pitIn, ...pitLane, pitOut].filter(Boolean);
        return { path, centerline: line, finish, sectors, pitIn, pitOut, pitPath, points: line.concat(finish ? [finish] : [], sectors, pitPath) };
    }
    function resize() {
        const rect = canvas.getBoundingClientRect(), ratio = window.devicePixelRatio || 1;
        const width = Math.max(1, Math.round(rect.width * ratio)), height = Math.max(1, Math.round(rect.height * ratio));
        if (canvas.width !== width || canvas.height !== height) { canvas.width = width; canvas.height = height; }
        ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
        return { width: rect.width, height: rect.height };
    }
    function computeViewportTransform(points, size, manualRad = 0) {
        const radians = Math.PI / 180, earthRadius = 6371000, pad = 24;
        const lat0 = points.reduce((sum, p) => sum + p.lat, 0) / points.length;
        const lon0 = points.reduce((sum, p) => sum + p.lon, 0) / points.length;
        const cosLat = Math.max(0.01, Math.cos(lat0 * radians));
        const local = points.map(p => ({ x: (p.lon - lon0) * radians * cosLat * earthRadius, y: (p.lat - lat0) * radians * earthRadius }));
        let best = { scale: -Infinity, rad: 0, midX: 0, midY: 0 };
        for (let deg = 0; deg < 180; deg++) {
            const rad = deg * radians, cos = Math.cos(rad), sin = Math.sin(rad);
            const rotated = local.map(p => ({ x: p.x * cos - p.y * sin, y: p.x * sin + p.y * cos }));
            const minX = Math.min(...rotated.map(p => p.x)), maxX = Math.max(...rotated.map(p => p.x));
            const minY = Math.min(...rotated.map(p => p.y)), maxY = Math.max(...rotated.map(p => p.y));
            const spanX = maxX - minX, spanY = maxY - minY;
            const scale = Math.min((size.width - pad * 2) / (spanX || 1e-9), (size.height - pad * 2) / (spanY || 1e-9));
            if (scale > best.scale) best = { scale, rad, midX: (minX + maxX) / 2, midY: (minY + maxY) / 2, lat0, lon0, cosLat };
        }
        const rad = best.rad + manualRad, cos = Math.cos(rad), sin = Math.sin(rad);
        const rotated = local.map(p => ({ x: p.x * cos - p.y * sin, y: p.x * sin + p.y * cos }));
        const minX = Math.min(...rotated.map(p => p.x)), maxX = Math.max(...rotated.map(p => p.x));
        const minY = Math.min(...rotated.map(p => p.y)), maxY = Math.max(...rotated.map(p => p.y));
        return { scale: Math.min((size.width - pad * 2) / (maxX - minX || 1e-9), (size.height - pad * 2) / (maxY - minY || 1e-9)), rad, midX: (minX + maxX) / 2, midY: (minY + maxY) / 2, lat0, lon0, cosLat };
    }
    function toScreen(lat, lon, transform, size) {
        const radians = Math.PI / 180, earthRadius = 6371000;
        const x = (lon - transform.lon0) * radians * transform.cosLat * earthRadius;
        const y = (lat - transform.lat0) * radians * earthRadius;
        const cos = Math.cos(transform.rad), sin = Math.sin(transform.rad);
        const rx = x * cos - y * sin, ry = x * sin + y * cos;
        return { x: size.width / 2 + (rx - transform.midX) * transform.scale, y: size.height / 2 - (ry - transform.midY) * transform.scale };
    }
    function trackFrame(pointValue, path, transform, size) {
        const p = toScreen(pointValue.lat, pointValue.lon, transform, size);
        if (path.length < 2) {
            const angle = ((pointValue.heading ?? 0) - 90) * Math.PI / 180;
            return { p, tx: Math.cos(angle), ty: Math.sin(angle) };
        }
        let best = { distance: Infinity, tx: 1, ty: 0, p, index: 0 };
        for (let i = 1; i < path.length; i++) {
            const a = toScreen(path[i - 1].lat, path[i - 1].lon, transform, size), b = toScreen(path[i].lat, path[i].lon, transform, size), dx = b.x - a.x, dy = b.y - a.y;
            const t = Math.max(0, Math.min(1, ((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy || 1)));
            const q = { x: a.x + t * dx, y: a.y + t * dy }, distance = (p.x - q.x) ** 2 + (p.y - q.y) ** 2;
            if (distance < best.distance) best = { distance, tx: dx / (Math.hypot(dx, dy) || 1), ty: dy / (Math.hypot(dx, dy) || 1), p: q, index: i - 1 };
        }
        return best;
    }
    function drawGate(pointValue, label, color, path, transform, size) {
        if (!pointValue) return;
        const frame = trackFrame(pointValue, path, transform, size), nx = -frame.ty, ny = frame.tx;
        const isPitGate = label.startsWith('PIT '), half = label === 'FINISH' ? 14 : isPitGate ? 9 : 12;
        if (label === 'FINISH') {
            const cell = 28 / 4, rowHeight = 9 / 3, angle = Math.atan2(ny, nx);
            ctx.save(); ctx.translate(frame.p.x, frame.p.y); ctx.rotate(angle);
            ctx.fillStyle = '#0f172a'; ctx.fillRect(-14, -4.5, 28, 9);
            for (let row = 0; row < 3; row++) for (let col = 0; col < 4; col++) {
                ctx.fillStyle = (row + col) % 2 ? '#0f172a' : '#f8fafc';
                ctx.fillRect(-14 + col * cell, -4.5 + row * rowHeight, cell, rowHeight);
            }
            ctx.strokeStyle = 'rgba(248,250,252,0.65)'; ctx.lineWidth = 0.7; ctx.strokeRect(-14, -4.5, 28, 9); ctx.restore();
            return;
        }
        ctx.strokeStyle = color; ctx.lineWidth = isPitGate ? 2.5 : 3; ctx.beginPath(); ctx.moveTo(frame.p.x - nx * half, frame.p.y - ny * half); ctx.lineTo(frame.p.x + nx * half, frame.p.y + ny * half); ctx.stroke();
        const side = pointValue.heading == null ? 1 : Math.sign(Math.cos(pointValue.heading * Math.PI / 180) * nx + Math.sin(pointValue.heading * Math.PI / 180) * ny) || 1;
        const x = frame.p.x + nx * side * (isPitGate ? 16 : 22), y = frame.p.y + ny * side * (isPitGate ? 16 : 22);
        ctx.font = isPitGate ? 'bold 8px monospace' : 'bold 12px sans-serif'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
        const height = isPitGate ? 12 : 20, width = ctx.measureText(label).width + (isPitGate ? 8 : 14); ctx.fillStyle = '#1e293b'; ctx.beginPath(); ctx.roundRect(x - width / 2, y - height / 2, width, height, height / 2); ctx.fill();
        ctx.strokeStyle = color; ctx.lineWidth = isPitGate ? 1 : 1.5; ctx.stroke();
        ctx.fillStyle = color; ctx.fillText(label, x, y); ctx.textAlign = 'start'; ctx.textBaseline = 'alphabetic';
    }
    function draw() {
        state.frame = 0;
        const size = resize();
        ctx.fillStyle = '#0f172a'; ctx.fillRect(0, 0, size.width, size.height);
        const geo = state.circuit;
        if (!geo || geo.path.length < 2) { ctx.fillStyle = '#94a3b8'; ctx.font = '13px monospace'; ctx.fillText('Select a circuit with track geometry', 16, 28); return; }
        const activePoints = geo.points;
        if (!activePoints.length) return;
        if (!state.viewport || state.viewport.geo !== geo || state.viewport.width !== size.width || state.viewport.height !== size.height || state.viewport.rotation !== rotationFor(state.slug)) {
            const rotation = rotationFor(state.slug);
            state.viewport = { geo, width: size.width, height: size.height, rotation, transform: computeViewportTransform(activePoints, size, rotation * Math.PI / 180) };
        }
        const transform = state.viewport.transform;
        const path = geo.path.map(p => toScreen(p.lat, p.lon, transform, size));
        ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.strokeStyle = '#1e293b'; ctx.lineWidth = 8;
        ctx.beginPath(); path.forEach((p, i) => i ? ctx.lineTo(p.x, p.y) : ctx.moveTo(p.x, p.y)); ctx.stroke();
        const sectorColors = ['#38bdf8', '#fbbf24', '#a78bfa'];
        const sectorPositions = geo.sectors.map(p => trackFrame(p, geo.centerline, transform, size).index).sort((a, b) => a - b);
        for (let i = 1; i < path.length; i++) {
            const sector = sectorPositions.filter(index => index < i - 1).length;
            ctx.strokeStyle = geo.sectors.length ? sectorColors[Math.min(2, sector)] : '#94a3b8'; ctx.lineWidth = 3;
            ctx.beginPath(); ctx.moveTo(path[i - 1].x, path[i - 1].y); ctx.lineTo(path[i].x, path[i].y); ctx.stroke();
        }
        drawGate(geo.finish, 'FINISH', '#f8fafc', geo.centerline, transform, size);
        geo.sectors.forEach((p, i) => drawGate(p, `S${i + 1}`, sectorColors[Math.min(2, i)], geo.centerline, transform, size));
        if (geo.pitPath.length >= 2) {
            const pitPoints = geo.pitPath.map(p => toScreen(p.lat, p.lon, transform, size));
            ctx.strokeStyle = colors.blue; ctx.lineWidth = 3; ctx.setLineDash([7, 5]); ctx.beginPath(); pitPoints.forEach((p, i) => i ? ctx.lineTo(p.x, p.y) : ctx.moveTo(p.x, p.y)); ctx.stroke(); ctx.setLineDash([]);
            drawGate(geo.pitIn, 'PIT IN', colors.blue, geo.centerline, transform, size);
            drawGate(geo.pitOut, 'PIT OUT', colors.blue, geo.centerline, transform, size);
        }
        const occupied = [];
        state.cars.forEach(car => {
            if (!car.target) return;
            const elapsed = Math.min(1, (Date.now() - car.changed) / 900);
            const lat = car.from.lat + (car.target.lat - car.from.lat) * elapsed, lon = car.from.lon + (car.target.lon - car.from.lon) * elapsed;
            const p = toScreen(lat, lon, transform, size), stale = Date.now() - car.timestamp > 10000;
            const color = stale ? colors.slate : car.inPit ? colors.amber : colors.green;
            const selected = String(car.car) === String(state.selected) || String(car.driver) === String(state.selected);
            const generic = !car.driver || /^(driver|car|vehicle|unknown)$/i.test(String(car.driver));
            const shortCode = (generic ? String(car.car) : String(car.driver)).trim().toUpperCase().slice(0, 3) || 'CAR';
            ctx.fillStyle = color; ctx.beginPath(); ctx.arc(p.x, p.y, 16, 0, Math.PI * 2); ctx.fill();
            ctx.strokeStyle = selected ? '#ffffff' : '#0f172a'; ctx.lineWidth = 2; ctx.stroke();
            ctx.fillStyle = '#0f172a'; ctx.font = 'bold 11px monospace'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'; ctx.fillText(shortCode, p.x, p.y + 0.5);
            const lap = car.lap == null || car.lap === '' ? '--' : `L${car.lap}`;
            const deltaText = Number.isFinite(car.delta) ? ` · ${car.delta >= 0 ? '+' : ''}${car.delta.toFixed(2)}s` : '';
            const secondLine = !stale && car.inPit ? 'PIT STOP' : `${lap}${deltaText}`;
            ctx.font = 'bold 10px monospace';
            const firstLine = `${car.speed} km/h`, labelWidth = Math.max(ctx.measureText(firstLine).width, ctx.measureText(secondLine).width) + 14;
            let labelY = p.y + 37;
            while (occupied.some(item => Math.abs(item.x - p.x) < (item.width + labelWidth) / 2 + 4 && Math.abs(item.y - labelY) < 24)) labelY += 24;
            occupied.push({ x: p.x, y: labelY, width: labelWidth });
            ctx.fillStyle = 'rgba(15,23,42,0.94)'; ctx.beginPath(); ctx.roundRect(p.x - labelWidth / 2, labelY - 15, labelWidth, 30, 7); ctx.fill();
            ctx.strokeStyle = '#334155'; ctx.lineWidth = 1; ctx.stroke();
            ctx.fillStyle = '#e2e8f0'; ctx.fillText(firstLine, p.x, labelY - 6);
            ctx.fillStyle = car.inPit ? colors.amber : Number.isFinite(car.delta) && car.delta > 0 ? '#f87171' : colors.green;
            ctx.fillText(secondLine, p.x, labelY + 7); ctx.textAlign = 'start'; ctx.textBaseline = 'alphabetic';
        });
        if ([...state.cars.values()].some(car => car.target && Date.now() - car.changed < 900)) state.frame = requestAnimationFrame(draw);
    }
    function ensureLoop() { if (!state.frame) state.frame = requestAnimationFrame(draw); }
    function rotationFor(slug) {
        if (!slug) return 0;
        try { return ((Number(localStorage.getItem(`liveTrackRotation_${slug}`)) || 0) % 360 + 360) % 360; } catch (_) { return 0; }
    }
    function normalizeCircuit(value) {
        if (!value || typeof value !== 'string') return '';
        const normalized = slugify(value);
        return normalized;
    }
    function bindCircuit(db, slug) {
        if (slug === state.slug) { draw(); return; }
        if (state.ref) state.ref.off('value', state.listener);
        state.slug = slug; state.circuit = null; state.viewport = null; state.ref = null;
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
        const rotate = document.getElementById('liveTrackRotate');
        if (rotate && !rotate.dataset.bound) {
            rotate.dataset.bound = 'true'; rotate.onclick = () => {
                if (!state.slug) return;
                const next = (rotationFor(state.slug) + 90) % 360;
                try { localStorage.setItem(`liveTrackRotation_${state.slug}`, String(next)); } catch (_) {}
                state.viewport = null; draw();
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
            const rawDelta = value.delta ?? value.deltaSec ?? value.deltaSeconds;
            const deltaValue = rawDelta == null || rawDelta === '' ? NaN : Number(rawDelta);
            state.cars.set(id, { from: car?.target || target, target, changed: now, timestamp: Number(value.timestamp || value.t || now), car: value.car || value.carName || id, driver: value.driver || value.driverName || 'Driver', speed: Math.round(Number(value.kmh ?? value.speed ?? 0)), lap: value.lap ?? value.currentLap ?? null, delta: Number.isFinite(deltaValue) ? deltaValue : null, inPit: value.inPit === true });
        });
        state.cars.forEach((_, id) => { if (!current.has(id)) state.cars.delete(id); });
        draw(); ensureLoop();
    }
    window.addEventListener('resize', draw);
    window.LiveTrackMap = { update };
})();