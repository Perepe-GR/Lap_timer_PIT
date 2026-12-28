// Pit Wall dashboard render helpers (classic script, shared global scope).
        // Loaded before app-core.js and live-timing.js so every module can reuse escapeHtml().
        // All Firebase-sourced values are rendered through DOM APIs (textContent / addEventListener)
        // or escaped with escapeHtml() before touching innerHTML.

        function escapeHtml(value) {
            return String(value ?? '')
                .replace(/&/g, '&amp;')
                .replace(/</g, '&lt;')
                .replace(/>/g, '&gt;')
                .replace(/"/g, '&quot;')
                .replace(/'/g, '&#39;');
        }

        function renderPendingRequests(teamName, requests) {
            const container = document.getElementById('pending-pilots-list');
            if (!container) return;
            container.innerHTML = '';
            try {
                if (!requests || typeof requests !== 'object') {
                    container.innerHTML = '<p class="text-slate-500 text-sm italic">No pending access requests.</p>';
                    return;
                }
                let count = 0;
                Object.keys(requests).forEach(requestKey => {
                    const req = requests[requestKey];
                    if (req && typeof req === 'object' && (req.status === 'PENDING' || !req.status)) {
                        count++;
                        const pid = req.id || requestKey;
                        const pname = req.name || pid;

                        const card = document.createElement('div');
                        card.className = 'bg-slate-900 p-3 rounded-lg border border-slate-700 flex justify-between items-center';

                        const info = document.createElement('div');
                        const nameEl = document.createElement('p');
                        nameEl.className = 'font-bold text-white text-sm';
                        nameEl.textContent = pname;
                        const metaEl = document.createElement('p');
                        metaEl.className = 'text-xs text-slate-400';
                        metaEl.textContent = `ID: ${pid} · Device: ${requestKey}`;
                        info.append(nameEl, metaEl);

                        const actions = document.createElement('div');
                        actions.className = 'flex gap-2';
                        const acceptBtn = document.createElement('button');
                        acceptBtn.type = 'button';
                        acceptBtn.className = 'bg-emerald-600 hover:bg-emerald-700 px-3 py-1 rounded text-xs font-bold text-white';
                        acceptBtn.textContent = 'Accept';
                        acceptBtn.addEventListener('click', () => window.updatePilotStatus(teamName, requestKey, 'ACCEPTED', pid, pname));
                        const rejectBtn = document.createElement('button');
                        rejectBtn.type = 'button';
                        rejectBtn.className = 'bg-red-600 hover:bg-red-700 px-3 py-1 rounded text-xs font-bold text-white';
                        rejectBtn.textContent = 'Reject';
                        rejectBtn.addEventListener('click', () => window.updatePilotStatus(teamName, requestKey, 'REJECTED', pid, pname));
                        actions.append(acceptBtn, rejectBtn);

                        card.append(info, actions);
                        container.appendChild(card);
                    }
                });
                if (count === 0) {
                    container.innerHTML = '<p class="text-slate-500 text-sm italic">No pending access requests.</p>';
                }
            } catch (err) {
                console.error('Error rendering requests:', err);
                container.innerHTML = '<p class="text-slate-500 text-sm italic">No pending access requests.</p>';
            }
        }

        function renderAcceptedPilots(teamName, requests) {
            const container = document.getElementById('accepted-pilots-list');
            if (!container) return;
            container.innerHTML = '';
            try {
                if (!requests || typeof requests !== 'object') {
                    container.innerHTML = '<p class="text-slate-500 text-sm italic">No accepted pilots in the team yet.</p>';
                    return;
                }
                let count = 0;
                Object.keys(requests).forEach(driverId => {
                    const req = requests[driverId];
                    if (req && typeof req === 'object' && req.status === 'ACCEPTED') {
                        count++;
                        const isDriving = (window.currentActiveDriverId === driverId);

                        const deviceData = (window.teamDevicesData && window.teamDevicesData[driverId]) || {};
                        const deviceStatus = deviceData.status || '';
                        const deviceLastSeen = deviceData.lastSeenTs || 0;

                        const pilotData = (window.teamPilotsData && window.teamPilotsData[driverId]) || {};
                        const pilotInfo = pilotData.info || {};
                        const driverStatus = deviceStatus || pilotInfo.status || 'READY';
                        const lastSeen = deviceLastSeen || pilotInfo.lastSeenTs || req.requestedAt || 0;
                        const isOffline = (driverStatus.toLowerCase() === 'offline' || driverStatus.toLowerCase() === 'disconnected' || (Date.now() - lastSeen > 35000));

                        const dotColor = isOffline ? 'bg-red-500' : (isDriving ? 'bg-emerald-500 animate-pulse' : 'bg-emerald-500');
                        const statusText = isOffline ? 'Offline' : (isDriving ? 'Driving (On Track)' : driverStatus);
                        const displayName = req.name || driverId;
                        const displayId = req.id || driverId;

                        const card = document.createElement('div');
                        card.className = `p-3 rounded-lg border flex flex-col sm:flex-row justify-between items-start sm:items-center gap-3 ${isOffline ? 'bg-slate-950/60 border-red-900/60' : (isDriving ? 'bg-emerald-950/40 border-emerald-500' : 'bg-slate-900 border-slate-700')}`;

                        const info = document.createElement('div');
                        const header = document.createElement('div');
                        header.className = 'flex items-center gap-2';
                        const dot = document.createElement('span');
                        dot.className = `inline-block w-2.5 h-2.5 rounded-full ${dotColor}`;
                        dot.title = statusText;
                        const nameEl = document.createElement('p');
                        nameEl.className = 'font-bold text-white text-sm';
                        nameEl.textContent = displayName;
                        header.append(dot, nameEl);
                        if (isDriving) {
                            const drivingBadge = document.createElement('span');
                            drivingBadge.className = 'bg-emerald-500 text-slate-950 text-xs font-extrabold px-2 py-0.5 rounded-full uppercase tracking-wider animate-pulse';
                            drivingBadge.textContent = 'DRIVING';
                            header.appendChild(drivingBadge);
                        }
                        const metaEl = document.createElement('p');
                        metaEl.className = 'text-xs text-slate-400';
                        metaEl.append(document.createTextNode(`ID: ${displayId} · Status: `));
                        const statusEl = document.createElement('span');
                        statusEl.className = isOffline ? 'text-red-400 font-bold' : 'text-emerald-400 font-bold';
                        statusEl.textContent = statusText;
                        metaEl.appendChild(statusEl);
                        info.append(header, metaEl);

                        const actions = document.createElement('div');
                        actions.className = 'flex flex-wrap gap-2';
                        const driveBtn = document.createElement('button');
                        driveBtn.type = 'button';
                        driveBtn.className = 'bg-cyan-600 hover:bg-cyan-700 px-3 py-1.5 rounded text-xs font-bold text-white shadow transition-colors';
                        driveBtn.textContent = '🏎️ Drive / To Car';
                        driveBtn.addEventListener('click', () => window.assignDriverToCar(teamName, driverId, displayName));
                        const removeBtn = document.createElement('button');
                        removeBtn.type = 'button';
                        removeBtn.className = 'bg-red-900/60 hover:bg-red-700 px-3 py-1.5 rounded text-xs font-bold text-red-200 border border-red-700 transition-colors';
                        removeBtn.textContent = '🗑️ Remove';
                        removeBtn.addEventListener('click', () => window.removePilotFromTeam(teamName, driverId, displayName));
                        actions.append(driveBtn, removeBtn);

                        card.append(info, actions);
                        container.appendChild(card);
                    }
                });
                if (count === 0) {
                    container.innerHTML = '<p class="text-slate-500 text-sm italic">No accepted pilots in the team yet.</p>';
                }
            } catch (err) {
                console.error('Error rendering accepted pilots:', err);
                container.innerHTML = '<p class="text-slate-500 text-sm italic">No accepted pilots in the team yet.</p>';
            }
        }

        function renderCircuitCardPreview(canvas, circuit) {
            const ctx = canvas?.getContext('2d');
            if (!ctx) return;
            const rect = canvas.getBoundingClientRect();
            const ratio = window.devicePixelRatio || 1;
            const width = Math.max(1, rect.width), height = Math.max(1, rect.height);
            canvas.width = Math.round(width * ratio);
            canvas.height = Math.round(height * ratio);
            ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
            ctx.fillStyle = '#0f172a'; ctx.fillRect(0, 0, width, height);
            let geo = circuit?.geojson;
            if (typeof geo === 'string') { try { geo = JSON.parse(geo); } catch (_) { return; } }
            if (!geo || typeof geo !== 'object') return;
            const point = value => {
                if (!value) return null;
                const lat = Number(Array.isArray(value) ? value[0] : value.lat);
                const lon = Number(Array.isArray(value) ? value[1] : (value.lon ?? value.lng));
                const heading = Array.isArray(value) ? null : Number(value.headingDeg ?? value.rumbo);
                return Number.isFinite(lat) && Number.isFinite(lon) && (lat !== 0 || lon !== 0)
                    ? { lat, lon, heading: Number.isFinite(heading) ? heading : null } : null;
            };
            const list = values => Array.isArray(values) ? values.map(point).filter(Boolean) : [];
            const centerline = list(geo.centerline), finish = point(geo.meta), sectors = list(geo.sectores);
            const path = centerline.length >= 3 ? centerline : (finish ? [finish, ...sectors, finish] : []);
            const pitIn = point(geo.boxesEntrada), pitOut = point(geo.boxesSalida);
            const pitLane = list(geo.pitLane || geo.pitLanePoints || geo.pitLanePath);
            const pitPath = [pitIn, ...pitLane, pitOut].filter(Boolean);
            const points = [...centerline, ...(finish ? [finish] : []), ...sectors, ...pitPath];
            if (path.length < 2 || !points.length) return;
            const rad = Math.PI / 180, radius = 6371000;
            const lat0 = points.reduce((sum, p) => sum + p.lat, 0) / points.length;
            const lon0 = points.reduce((sum, p) => sum + p.lon, 0) / points.length;
            const cosLat = Math.max(0.01, Math.cos(lat0 * rad));
            const local = points.map(p => ({ x: (p.lon - lon0) * rad * cosLat * radius, y: (p.lat - lat0) * rad * radius }));
            const pad = 24;
            let best = { scale: -Infinity, angle: 0, midX: 0, midY: 0 };
            for (let degrees = 0; degrees <= 175; degrees += 5) {
                const angle = degrees * rad, cos = Math.cos(angle), sin = Math.sin(angle);
                const rotated = local.map(p => ({ x: p.x * cos - p.y * sin, y: p.x * sin + p.y * cos }));
                const minX = Math.min(...rotated.map(p => p.x)), maxX = Math.max(...rotated.map(p => p.x));
                const minY = Math.min(...rotated.map(p => p.y)), maxY = Math.max(...rotated.map(p => p.y));
                const scale = Math.min((width - pad * 2) / (maxX - minX || 1e-9), (height - pad * 2) / (maxY - minY || 1e-9));
                if (scale > best.scale + 1e-9) best = { scale, angle, midX: (minX + maxX) / 2, midY: (minY + maxY) / 2 };
            }
            const { scale, angle, midX, midY } = best;
            const cos = Math.cos(angle), sin = Math.sin(angle);
            const screen = p => {
                const x = (p.lon - lon0) * rad * cosLat * radius, y = (p.lat - lat0) * rad * radius;
                const rx = x * cos - y * sin, ry = x * sin + y * cos;
                return { x: width / 2 + (rx - midX) * scale, y: height / 2 - (ry - midY) * scale };
            };
            const screenPath = path.map(screen);
            ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.strokeStyle = '#94a3b8'; ctx.lineWidth = 2.5;
            ctx.beginPath(); screenPath.forEach((p, i) => i ? ctx.lineTo(p.x, p.y) : ctx.moveTo(p.x, p.y));
            if (centerline.length >= 3) ctx.closePath();
            ctx.stroke();
            const frame = value => {
                const p = screen(value); let best = { distance: Infinity, tx: 1, ty: 0, p };
                for (let i = 1; i < screenPath.length; i++) {
                    const a = screenPath[i - 1], b = screenPath[i], dx = b.x - a.x, dy = b.y - a.y;
                    const t = Math.max(0, Math.min(1, ((p.x-a.x)*dx+(p.y-a.y)*dy)/(dx*dx+dy*dy||1)));
                    const q = { x:a.x+t*dx, y:a.y+t*dy }, distance = (p.x-q.x)**2+(p.y-q.y)**2;
                    if (distance < best.distance) best = { distance, tx:dx/(Math.hypot(dx,dy)||1), ty:dy/(Math.hypot(dx,dy)||1), p:q };
                }
                return best;
            };
            const gate = (value, label, color, length) => {
                if (!value) return;
                const f = frame(value), nx = -f.ty, ny = f.tx;
                if (label === 'FINISH') {
                    ctx.save(); ctx.translate(f.p.x, f.p.y); ctx.rotate(Math.atan2(ny, nx));
                    ctx.fillStyle = '#34d399'; ctx.fillRect(-14, -5.5, 28, 11);
                    for (let row=0; row<3; row++) for (let col=0; col<4; col++) {
                        ctx.fillStyle = (row+col)%2 ? '#0f172a' : '#f8fafc'; ctx.fillRect(-14+col*7, -4.5+row*3, 7, 3);
                    }
                    ctx.strokeStyle = '#34d399'; ctx.lineWidth = 1; ctx.strokeRect(-14,-5.5,28,11); ctx.restore();
                    ctx.fillStyle = '#34d399'; ctx.font = 'bold 8px monospace'; ctx.textAlign = 'center'; ctx.fillText('FINISH', f.p.x, f.p.y-9); ctx.textAlign = 'start'; return;
                }
                ctx.strokeStyle = color; ctx.lineWidth = 2; ctx.beginPath(); ctx.moveTo(f.p.x-nx*length/2,f.p.y-ny*length/2); ctx.lineTo(f.p.x+nx*length/2,f.p.y+ny*length/2); ctx.stroke();
                ctx.fillStyle = color; ctx.font = 'bold 7px monospace'; ctx.textAlign = 'center'; ctx.fillText(label,f.p.x+nx*10,f.p.y+ny*10); ctx.textAlign = 'start';
            };
            sectors.forEach((sector, i) => gate(sector, `S${i+1}`, '#fbbf24', 14));
            gate(finish, 'FINISH', '#34d399', 14);
            if (pitPath.length >= 2) {
                ctx.strokeStyle = '#38bdf8'; ctx.lineWidth = 2; ctx.setLineDash([5,4]); ctx.beginPath();
                pitPath.map(screen).forEach((p,i) => i ? ctx.lineTo(p.x,p.y) : ctx.moveTo(p.x,p.y)); ctx.stroke(); ctx.setLineDash([]);
                gate(pitIn, 'PIT IN', '#38bdf8', 9); gate(pitOut, 'PIT OUT', '#38bdf8', 9);
            }
        }

        window.escapeHtml = escapeHtml;
        window.renderPendingRequests = renderPendingRequests;
        window.renderAcceptedPilots = renderAcceptedPilots;
        window.renderCircuitCardPreview = renderCircuitCardPreview;
