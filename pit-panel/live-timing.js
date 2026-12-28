        function formatMs(ms) {
            if (!ms || isNaN(ms) || ms <= 0) return '--:--.---';
            const totalSec = ms / 1000;
            const min = Math.floor(totalSec / 60);
            const sec = (totalSec % 60).toFixed(3);
            const secStr = (sec < 10 ? '0' : '') + sec;
            return min > 0 ? `${min}:${secStr}` : secStr;
        }

        function updateTargetCarSelector(liveData) {
            const select = document.getElementById('instruction-target-car');
            if (!select) return;
            const currentVal = select.value;
            select.innerHTML = '<option value="ALL">📢 Broadcast to All Cars (All Pilots)</option>';
            if (liveData && typeof liveData === 'object') {
                Object.keys(liveData).forEach(carId => {
                    const t = liveData[carId];
                    if (t && typeof t === 'object') {
                        const carName = t.car || t.carName || carId;
                        const driverName = t.driver || t.driverName || 'Driver 1';
                        const opt = document.createElement('option');
                        opt.value = carName;
                        opt.textContent = `🏎️ ${carName} (${driverName})`;
                        select.appendChild(opt);
                    }
                });
            }
            if (window.teamPilotsData && typeof window.teamPilotsData === 'object') {
                Object.keys(window.teamPilotsData).forEach(driverId => {
                    const pilot = window.teamPilotsData[driverId];
                    if (pilot && pilot.info && pilot.info.status === 'ACCEPTED') {
                        const driverName = pilot.info.name || driverId;
                        let exists = false;
                        for (let i = 0; i < select.options.length; i++) {
                            if (select.options[i].value.toLowerCase() === driverName.toLowerCase()) exists = true;
                        }
                        if (!exists) {
                            const opt = document.createElement('option');
                            opt.value = driverName;
                            opt.textContent = `👤 Driver: ${driverName}`;
                            select.appendChild(opt);
                        }
                    }
                });
            }
            if (currentVal) select.value = currentVal;
        }

        function renderLiveTiming(liveData) {
            if (window.LiveTrackMap) LiveTrackMap.update(liveData, db);
            updateTargetCarSelector(liveData);
            const tbody = document.getElementById('live-timing-tbody');
            if (!tbody) return;
            tbody.innerHTML = '';

            if (!liveData || typeof liveData !== 'object') {
                tbody.innerHTML = '<tr><td colspan="8" class="p-4 text-center text-slate-500 italic">Waiting for live telemetry data from connected cars...</td></tr>';
                return;
            }

            let count = 0;
            Object.keys(liveData).forEach(carId => {
                const t = liveData[carId];
                if (t && typeof t === 'object') {
                    count++;
                    const tr = document.createElement('tr');
                    tr.className = 'hover:bg-slate-700/30 transition-colors';

                    const carName = t.car || t.carName || carId;
                    const driverName = t.driver || t.driverName || 'Driver 1';
                    const lap = (t.lap !== undefined) ? t.lap : (t.currentLap || 0);
                    const speed = (t.kmh !== undefined) ? t.kmh : (t.speed || 0);
                    const battery = (t.bat !== undefined) ? `${t.bat}%` : (t.battery ? `${t.battery}%` : '--');
                    const lastLap = formatMs(t.lastMs || t.timeMs || t.last);
                    const bestLap = formatMs(t.bestMs || t.best);

                    let nSectors = t.sectores || t.sectorCount || (Array.isArray(t.splits) ? Math.max(3, t.splits.length) : 3);
                    let sectorHtml = '';
                    for (let i = 0; i < nSectors; i++) {
                        let spVal = (t.splits && t.splits[i] && t.splits[i] > 0) ? formatMs(t.splits[i]) : '--.--';
                        let isCompleted = (t.splits && t.splits[i] && t.splits[i] > 0);
                        sectorHtml += `<span class="bg-slate-900 px-1.5 py-0.5 rounded border ${isCompleted ? 'border-emerald-700 text-emerald-300' : 'border-slate-700 text-slate-500'} inline-block my-0.5" title="S${i+1}">S${i+1}: ${escapeHtml(spVal)}</span> `;
                    }

                    let pilotInfo = (window.teamPilotsData && (window.teamPilotsData[carId] || window.teamPilotsData[driverName])) || {};
                    let pilotStatus = (pilotInfo.info && pilotInfo.info.status) || 'ONLINE';
                    let lastSeen = (pilotInfo.info && pilotInfo.info.lastSeenTs) || t.timestamp || t.t || Date.now();
                    let isOffline = (pilotStatus.toLowerCase() === 'offline' || pilotStatus.toLowerCase() === 'disconnected' || (Date.now() - lastSeen > 35000));
                    let dotColor = isOffline ? 'bg-red-500' : 'bg-emerald-500 animate-pulse';
                    let titleText = isOffline ? 'Offline / Disconnected' : 'Telemetry Live';

                    tr.innerHTML = `
                        <td class="p-3">
                            <div class="font-bold text-white">${escapeHtml(carName)}</div>
                            <div class="text-xs text-slate-400">${escapeHtml(driverName)}</div>
                        </td>
                        <td class="p-3 text-center font-bold text-amber-400 font-mono">${escapeHtml(lap)}</td>
                        <td class="p-3 text-center font-mono text-slate-200">${escapeHtml(speed)} <span class="text-xs text-slate-500">km/h</span></td>
                        <td class="p-3 text-center font-mono text-slate-300">${escapeHtml(battery)}</td>
                        <td class="p-3 text-right font-mono text-emerald-400 font-semibold">${escapeHtml(lastLap)}</td>
                        <td class="p-3 text-right font-mono text-purple-400 font-bold">${escapeHtml(bestLap)}</td>
                        <td class="p-3 text-center font-mono text-xs text-slate-300">
                            ${sectorHtml}
                        </td>
                        <td class="p-3 text-center">
                            <span class="inline-block w-3 h-3 rounded-full ${dotColor}" title="${titleText}"></span>
                        </td>
                    `;
                    tr.style.cursor = 'pointer';
                    tr.title = 'Click to toggle session lap history';
                    tr.onclick = () => toggleCarLapHistory(window.teamName, carName, carId);
                    tbody.appendChild(tr);

                    const carKey = carName.toUpperCase().replace(/[^A-Z0-9]/g, '_');
                    if (window.expandedHistoryCars && window.expandedHistoryCars.has(carKey)) {
                        const nextRowId = `history-row-${carId.replace(/[^a-zA-Z0-9]/g, '_')}`;
                        const expTr = document.createElement('tr');
                        expTr.id = nextRowId;
                        expTr.className = 'bg-slate-950/80 border-b border-slate-700/60';
                        expTr.innerHTML = `
                            <td colspan="8" class="p-4">
                                <div class="space-y-3">
                                    <div class="flex justify-between items-center">
                                        <h4 class="font-bold text-sky-400 text-sm flex items-center gap-2">
                                            <span>📈 Session Lap History · ${escapeHtml(carName)}</span>
                                        </h4>
                                        <span class="text-xs text-slate-400 italic">Click row again to collapse</span>
                                    </div>
                                    <div id="history-content-${escapeHtml(nextRowId)}" class="max-h-[1650px] overflow-y-auto rounded-lg border border-slate-800 bg-slate-900/60 p-2">
                                        <p class="text-slate-500 text-xs italic text-center py-2">Loading session laps from Firebase (/laps/${escapeHtml(carName)})...</p>
                                    </div>
                                </div>
                            </td>
                        `;
                        tbody.appendChild(expTr);

                        fetchLapsWithFallback(window.teamName, carName, carId).then(lapsData => {
                            const contentDiv = document.getElementById(`history-content-${nextRowId}`);
                            if (!contentDiv) return;

                            window.renderedLapCounts = window.renderedLapCounts || {};
                            let lapsList = [];
                            if (lapsData && typeof lapsData === 'object') {
                                Object.keys(lapsData).forEach(key => {
                                    const l = lapsData[key];
                                    if (l && typeof l === 'object') {
                                        lapsList.push(l);
                                    }
                                });
                            }

                            const currentCount = lapsList.length;
                            if (window.renderedLapCounts[nextRowId] === currentCount && document.getElementById(`laps-tbody-${nextRowId}`)) {
                                return;
                            }
                            window.renderedLapCounts[nextRowId] = currentCount;

                            if (currentCount === 0) {
                                contentDiv.innerHTML = `<p class="text-slate-500 text-xs italic text-center py-2">No completed laps recorded yet for ${escapeHtml(carName)}. (Negative Test: Ready)</p>`;
                                return;
                            }

                            const table = document.createElement('table');
                            table.className = 'w-full text-left border-collapse text-xs';
                            table.innerHTML = `
                                <thead>
                                    <tr class="border-b border-slate-700 text-slate-400 uppercase bg-slate-900">
                                        <th class="p-2 text-center">Lap</th>
                                        <th class="p-2 font-mono text-right">Time</th>
                                        <th class="p-2 text-center">Driver</th>
                                        <th class="p-2 text-center">Sectors</th>
                                    </tr>
                                </thead>
                                <tbody id="laps-tbody-${nextRowId}" class="divide-y divide-slate-800 font-mono"></tbody>
                            `;
                            contentDiv.innerHTML = '';
                            contentDiv.appendChild(table);

                            const tBody = document.getElementById(`laps-tbody-${nextRowId}`);
                            lapsList.forEach(l => {
                                const lapNum = l.n !== undefined ? l.n : (l.number || '-');
                                const lapTime = formatMs(l.ms !== undefined ? l.ms : l.lapMs);
                                const driver = l.d || l.driver || 'Driver 1';

                                let sectorsText = '--.--';
                                if (l.sectors && typeof l.sectors === 'object') {
                                    let secArr = [];
                                    Object.keys(l.sectors).sort().forEach(sk => {
                                        secArr.push(`S${sk}: ${formatMs(l.sectors[sk])}`);
                                    });
                                    sectorsText = secArr.join(' · ');
                                } else if (Array.isArray(l.s)) {
                                    sectorsText = l.s.map((sp, idx) => `S${idx+1}: ${formatMs(sp)}`).join(' · ');
                                }

                                const row = document.createElement('tr');
                                row.className = 'hover:bg-slate-800/50';
                                row.innerHTML = `
                                    <td class="p-2 text-center font-bold text-amber-400">${escapeHtml(lapNum)}</td>
                                    <td class="p-2 text-right font-bold text-emerald-400">${escapeHtml(lapTime)}</td>
                                    <td class="p-2 text-center text-slate-300 font-sans">${escapeHtml(driver)}</td>
                                    <td class="p-2 text-center text-slate-400 text-xs">${escapeHtml(sectorsText)}</td>
                                `;
                                tBody.appendChild(row);
                            });
                        }).catch(err => {
                            const contentDiv = document.getElementById(`history-content-${nextRowId}`);
                            if (contentDiv) {
                                contentDiv.innerHTML = `<p class="text-red-400 text-xs italic text-center py-2">Error loading lap history: ${escapeHtml(err.message)}</p>`;
                            }
                        });
                    }
                }
            });

            if (count === 0) {
                tbody.innerHTML = '<tr><td colspan="8" class="p-4 text-center text-slate-500 italic">Waiting for live telemetry data from connected cars...</td></tr>';
            }
        }

        window.expandedHistoryCars = window.expandedHistoryCars || new Set();

        window.toggleCarLapHistory = function(teamName, carName, carId) {
            const carKey = carName.toUpperCase().replace(/[^A-Z0-9]/g, '_');
            if (window.expandedHistoryCars.has(carKey)) {
                window.expandedHistoryCars.delete(carKey);
            } else {
                window.expandedHistoryCars.add(carKey);
            }
            if (window.pitCache && window.pitCache.live) {
                renderLiveTiming(window.pitCache.live);
            }
        };

        async function fetchLapsWithFallback(teamName, carName, carId) {
            const carKey = carName.toUpperCase().replace(/[^A-Z0-9]/g, '_');
            const paths = [
                `rooms/${teamName}/laps/${carKey}`,
                `rooms/${teamName}/laps/${carId}`,
                `rooms/${teamName}/laps/${carName}`
            ];
            for (const p of paths) {
                try {
                    const snap = await db.ref(p).once('value');
                    const val = snap.val();
                    if (val && typeof val === 'object' && Object.keys(val).length > 0) {
                        return val;
                    }
                } catch (e) {}
            }
            return null;
        }

        window.assignDriverToCar = function(teamName, driverId, driverName) {
            if (!confirm(`Are you sure you want to assign ${driverName || driverId} to drive now? This will notify the cockpit app.`)) return;
            try {
                db.ref(`rooms/${teamName}/session/currentPilotId`).set(driverId);
                db.ref(`rooms/${teamName}/instructions`).set({
                    text: `DRIVER CHANGE: ${driverName || driverId} TO DRIVE`,
                    message: `DRIVER CHANGE: ${driverName || driverId} TO DRIVE`,
                    bg: 'verde',
                    timestamp: Date.now(),
                    t: Date.now()
                });
            } catch (err) {
                console.error('Error assigning driver to car:', err);
            }
        };

        window.sendQuickCommand = function(commandText, bgKey = 'amarillo') {
            if (!window.teamName || !commandText) return;
            const targetCar = document.getElementById('instruction-target-car')?.value || 'ALL';
            db.ref(`rooms/${window.teamName}/instructions`).set({
                text: commandText,
                message: commandText,
                bg: bgKey,
                targetCar: targetCar,
                timestamp: Date.now(),
                t: Date.now()
            }).then(() => {
                const input = document.getElementById('instruction-input');
                if (input) input.value = '';
            }).catch(err => {
                console.error('Error transmitting quick command:', err);
            });
        };

        window.sendFlag = function(flagType, text, bgKey) {
            if (!window.teamName) return;
            const targetCar = document.getElementById('instruction-target-car')?.value || 'ALL';
            db.ref(`rooms/${window.teamName}/instructions`).set({
                text: text,
                message: text,
                flag: flagType,
                bg: bgKey,
                targetCar: targetCar,
                timestamp: Date.now(),
                t: Date.now()
            }).catch(err => {
                console.error('Error transmitting flag:', err);
            });
        };

        document.getElementById('instruction-form').addEventListener('submit', (e) => {
            e.preventDefault();
            const message = document.getElementById('instruction-input').value.trim();
            if (!message || !window.teamName) return;
            const targetCar = document.getElementById('instruction-target-car')?.value || 'ALL';

            db.ref(`rooms/${window.teamName}/instructions`).set({
                text: message,
                message: message,
                bg: 'amarillo',
                targetCar: targetCar,
                timestamp: Date.now(),
                t: Date.now()
            }).then(() => {
                document.getElementById('instruction-input').value = '';
            }).catch(err => {
                console.error('Error transmitting instruction:', err);
            });
        });

        window.updateTargetCarSelector = updateTargetCarSelector;
        window.formatMs = formatMs;
        window.renderLiveTiming = renderLiveTiming;
        window.fetchLapsWithFallback = fetchLapsWithFallback;
