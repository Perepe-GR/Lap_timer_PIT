/**
 * Telemetry CSV importer for the Pit Wall circuit editor.
 * Mirrors tools/prepare_circuit_session.py so raw GPS logs at any frequency
 * (ElapsedRealtimeMs/time, Lat, Lon, Kmh/speed) produce clean laps, a bounded
 * averaged centerline and demo/ghost payloads ([dtMs, lat, lon, speedKmh]).
 */
(function () {
    'use strict';

    const MAX_SHIFT_M = 3.5;
    const MAX_CLOSURE_M = 1.0;
    const MAX_STOP_S = 5.0;
    const MAX_OFFTRACK_M = 30.0;
    const MIN_LAP_MS = 10000;
    const STOP_SPEED_KMH = 5.0;
    const MIN_LAP_ROWS = 10;
    const FALLBACK_SPACING_M = 4.0;
    const MAX_CENTERLINE_NODES = 240;
    const DEFAULT_GATE_HALF_WIDTH_M = 15.0;

    const COLUMN_ALIASES = {
        time: ['time_ms', 'timems', 't_ms', 'tms', 'time', 't', 'timestamp', 'rawtimems', 'ts', 'elapsedrealtimems', 'timestamputc'],
        lat: ['lat', 'latitude', 'gps_lat', 'latitud'],
        lon: ['lon', 'lng', 'longitude', 'gps_lon', 'longitud'],
        speed: ['speedkmh', 'speed_kmh', 'speed', 'speedkm', 'spd', 'vel', 'v', 'kmh']
    };

    function round(value, scale) {
        return Math.round(value * scale) / scale;
    }

    /** Local tangent plane in meters anchored at the FINISH gate. */
    function frameAt(lat0, lon0) {
        const ky = 110540.0;
        const kx = 111320.0 * Math.cos(lat0 * Math.PI / 180);
        return {
            x: lon => (lon - lon0) * kx,
            y: lat => (lat - lat0) * ky,
            lat: y => lat0 + y / ky,
            lon: x => lon0 + x / kx
        };
    }

    function normalizeHeader(name) {
        return String(name || '')
            .replace(/^\uFEFF/, '')
            .trim()
            .toLowerCase()
            .split('')
            .filter(ch => /[a-z0-9_]/.test(ch))
            .join('');
    }

    function detectColumns(header) {
        const normalized = header.map(normalizeHeader);
        const mapping = {};
        Object.keys(COLUMN_ALIASES).forEach(key => {
            const idx = normalized.findIndex(col => COLUMN_ALIASES[key].indexOf(col) !== -1);
            if (idx !== -1) mapping[key] = idx;
        });
        return mapping;
    }

    function splitCsvLine(line) {
        const cells = [];
        let current = '';
        let quoted = false;
        for (let i = 0; i < line.length; i++) {
            const ch = line[i];
            if (ch === '"') {
                if (quoted && line[i + 1] === '"') { current += '"'; i++; }
                else quoted = !quoted;
            } else if ((ch === ',' || ch === ';' || ch === '\t') && !quoted) {
                cells.push(current);
                current = '';
            } else current += ch;
        }
        cells.push(current);
        return cells.map(cell => cell.trim());
    }

    /** Reads any-frequency telemetry rows; speed stays null when the column is absent. */
    function readRows(csvText) {
        const lines = String(csvText || '').replace(/^\uFEFF/, '').split(/\r\n|\n|\r/).filter(line => line.trim().length);
        if (!lines.length) return [];
        const first = splitCsvLine(lines[0]);
        const mapping = detectColumns(first);
        const hasHeader = ['time', 'lat', 'lon'].every(key => mapping[key] !== undefined);
        const index = hasHeader ? mapping : { time: 0, lat: 1, lon: 2, speed: 3 };
        const rows = [];
        for (let i = hasHeader ? 1 : 0; i < lines.length; i++) {
            const cells = splitCsvLine(lines[i]);
            const t = Number(cells[index.time]);
            const lat = Number(cells[index.lat]);
            const lon = Number(cells[index.lon]);
            if (!Number.isFinite(t) || !Number.isFinite(lat) || !Number.isFinite(lon)) continue;
            const speed = index.speed === undefined ? NaN : Number(cells[index.speed]);
            rows.push({ t, lat, lon, speed: Number.isFinite(speed) ? speed : null });
        }
        rows.sort((a, b) => a.t - b.t);
        return rows;
    }

    /** Derives speed (km/h) from consecutive positions when the log has no speed column. */
    function withDerivedSpeed(rows, frame) {
        for (let i = 0; i < rows.length; i++) {
            const row = rows[i];
            if (row.speed !== null) continue;
            const a = rows[i - 1] || row;
            const b = rows[i + 1] || row;
            const dt = b.t - a.t;
            const dist = Math.hypot(frame.x(b.lon) - frame.x(a.lon), frame.y(b.lat) - frame.y(a.lat));
            row.speed = dt > 0 ? (dist / (dt / 1000)) * 3.6 : 0;
        }
        return rows;
    }

    function gateSegment(gate, frame) {
        const gx = frame.x(Number(gate.lon));
        const gy = frame.y(Number(gate.lat));
        const heading = (Number(gate.rumbo) || 0) * Math.PI / 180;
        const hx = Math.sin(heading), hy = Math.cos(heading);
        const px = Math.cos(heading), py = -Math.sin(heading);
        const left = Number.isFinite(Number(gate.anchoIzq)) ? Number(gate.anchoIzq) : DEFAULT_GATE_HALF_WIDTH_M;
        const right = Number.isFinite(Number(gate.anchoDer)) ? Number(gate.anchoDer) : DEFAULT_GATE_HALF_WIDTH_M;
        return { ax: gx - px * left, ay: gy - py * left, bx: gx + px * right, by: gy + py * right, hx, hy };
    }

    /** Forward crossings of the gate segment, as fractional row indices. */
    function findCrossings(rows, frame, gate) {
        const { ax, ay, bx, by, hx, hy } = gateSegment(gate, frame);
        const ex = bx - ax, ey = by - ay;
        const crossings = [];
        for (let i = 0; i < rows.length - 1; i++) {
            const p1x = frame.x(rows[i].lon), p1y = frame.y(rows[i].lat);
            const p2x = frame.x(rows[i + 1].lon), p2y = frame.y(rows[i + 1].lat);
            const dx = p2x - p1x, dy = p2y - p1y;
            const denom = dx * ey - dy * ex;
            if (Math.abs(denom) < 1e-9) continue;
            const u = ((ax - p1x) * ey - (ay - p1y) * ex) / denom;
            const v = ((ax - p1x) * dy - (ay - p1y) * dx) / denom;
            if (u >= 0 && u <= 1 && v >= 0 && v <= 1 && dx * hx + dy * hy > 0) crossings.push(i + u);
        }
        return crossings;
    }

    function interpolateRow(rows, pos) {
        const i = Math.max(0, Math.min(Math.floor(pos), rows.length - 2));
        const f = pos - i;
        const a = rows[i], b = rows[i + 1];
        return {
            t: a.t + (b.t - a.t) * f,
            lat: a.lat + (b.lat - a.lat) * f,
            lon: a.lon + (b.lon - a.lon) * f,
            speed: a.speed + (b.speed - a.speed) * f
        };
    }

    function buildLaps(rows, crossings) {
        const laps = [];
        for (let k = 0; k < crossings.length - 1; k++) {
            const p0 = crossings[k], p1 = crossings[k + 1];
            const i0 = Math.floor(p0), i1 = Math.floor(p1);
            const lap = [interpolateRow(rows, p0)];
            for (let i = i0 + 1; i <= i1 && i < rows.length; i++) lap.push(rows[i]);
            lap.push(interpolateRow(rows, p1));
            laps.push(lap);
        }
        return laps;
    }

    function polylineLengths(points) {
        const cum = [0];
        for (let i = 1; i < points.length; i++) {
            cum.push(cum[i - 1] + Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]));
        }
        return cum;
    }

    function projectOnPolyline(px, py, xy, cum) {
        let bestD2 = Infinity, bestS = 0;
        for (let i = 0; i < xy.length - 1; i++) {
            const ax = xy[i][0], ay = xy[i][1];
            const sx = xy[i + 1][0] - ax, sy = xy[i + 1][1] - ay;
            const len2 = sx * sx + sy * sy;
            if (len2 < 1e-9) continue;
            const u = Math.max(0, Math.min(1, ((px - ax) * sx + (py - ay) * sy) / len2));
            const qx = ax + u * sx, qy = ay + u * sy;
            const d2 = (px - qx) * (px - qx) + (py - qy) * (py - qy);
            if (d2 < bestD2) { bestD2 = d2; bestS = cum[i] + u * (cum[i + 1] - cum[i]); }
        }
        return [bestS, Math.sqrt(bestD2)];
    }

    function lapProblem(lap, frame, baseXY, baseCum) {
        if (lap.length < MIN_LAP_ROWS) return 'too-short';
        const duration = lap[lap.length - 1].t - lap[0].t;
        if (duration < MIN_LAP_MS) return 'short-time';
        let stopMs = 0;
        for (let i = 1; i < lap.length; i++) {
            const dt = lap[i].t - lap[i - 1].t;
            if (dt > MAX_STOP_S * 1000) return 'time-gap';
            if (lap[i].speed < STOP_SPEED_KMH) {
                stopMs += dt;
                if (stopMs > MAX_STOP_S * 1000) return 'stopped';
            } else stopMs = 0;
        }
        for (let i = 0; baseXY.length && i < lap.length; i++) {
            const row = lap[i];
            const [, dist] = projectOnPolyline(frame.x(row.lon), frame.y(row.lat), baseXY, baseCum);
            if (dist > MAX_OFFTRACK_M) return 'off-track';
        }
        return null;
    }

    /** Keeps the native per-row dtMs from the telemetry log (no fixed-rate resampling). */
    function buildPoints(lap, snapClose) {
        const pts = [];
        let prevT = lap[0].t;
        for (let i = 0; i < lap.length; i++) {
            const row = lap[i];
            const dt = i === 0 ? 0 : Math.max(0, row.t - prevT);
            prevT = row.t;
            pts.push([Math.round(dt), round(row.lat, 1e7), round(row.lon, 1e7), round(row.speed, 100)]);
        }
        if (snapClose && pts.length >= 2) {
            pts[pts.length - 1][1] = pts[0][1];
            pts[pts.length - 1][2] = pts[0][2];
        }
        return pts;
    }

    /** Resamples a closed loop in meters so a telemetry lap can anchor the averaged centerline. */
    function resampleLoop(points) {
        const cum = polylineLengths(points);
        const total = cum[cum.length - 1];
        if (!(total > 0)) return points.map(p => p.slice());
        const count = Math.max(3, Math.min(MAX_CENTERLINE_NODES, Math.round(total / FALLBACK_SPACING_M)));
        const out = [];
        let seg = 0;
        for (let k = 0; k < count; k++) {
            const target = total * k / count;
            while (seg < points.length - 2 && cum[seg + 1] < target) seg++;
            const span = cum[seg + 1] - cum[seg];
            const u = span > 1e-9 ? (target - cum[seg]) / span : 0;
            out.push([
                points[seg][0] + (points[seg + 1][0] - points[seg][0]) * u,
                points[seg][1] + (points[seg + 1][1] - points[seg][1]) * u
            ]);
        }
        return out;
    }

    /** Averages every clean lap onto the anchor polyline, bounded to MAX_SHIFT_M per node. */
    function refineCenterline(anchorLatLon, cleanLaps, frame) {
        const baseXY = anchorLatLon.map(([lat, lon]) => [frame.x(lon), frame.y(lat)]);
        const baseCum = polylineLengths(baseXY);
        const total = baseCum[baseCum.length - 1];
        if (!(total > 0)) return baseXY.map(p => p.slice());
        const acc = baseXY.map(() => [0, 0]);
        let used = 0;
        cleanLaps.forEach(lap => {
            const lapXY = lap.map(r => [frame.x(r.lon), frame.y(r.lat)]);
            const lapCum = polylineLengths(lapXY);
            const lapLen = lapCum[lapCum.length - 1];
            if (!(lapLen > 0)) return;
            used++;
            let seg = 0;
            for (let k = 0; k < baseCum.length; k++) {
                const target = lapLen * baseCum[k] / total;
                while (seg < lapCum.length - 2 && lapCum[seg + 1] < target) seg++;
                const span = lapCum[seg + 1] - lapCum[seg];
                const u = span > 1e-9 ? (target - lapCum[seg]) / span : 0;
                const ax = lapXY[seg][0], ay = lapXY[seg][1];
                acc[k][0] += ax + (lapXY[seg + 1][0] - ax) * u;
                acc[k][1] += ay + (lapXY[seg + 1][1] - ay) * u;
            }
        });
        if (!used) return baseXY.map(p => p.slice());
        return baseXY.map((point, k) => {
            const dx = acc[k][0] / used - point[0];
            const dy = acc[k][1] / used - point[1];
            const shift = Math.hypot(dx, dy);
            const scale = shift > MAX_SHIFT_M ? MAX_SHIFT_M / shift : 1;
            return [point[0] + dx * scale, point[1] + dy * scale];
        });
    }

    function anchorFromLap(lap, frame) {
        const xy = lap.map(r => [frame.x(r.lon), frame.y(r.lat)]);
        return resampleLoop(xy).map(([x, y]) => [frame.lat(y), frame.lon(x)]);
    }

    function toPair(pt) {
        if (!pt) return null;
        const lat = Number(Array.isArray(pt) ? pt[0] : pt.lat);
        const lon = Number(Array.isArray(pt) ? pt[1] : (pt.lon !== undefined ? pt.lon : pt.lng));
        return Number.isFinite(lat) && Number.isFinite(lon) ? [lat, lon] : null;
    }

    /**
     * Parses a raw telemetry CSV against the FINISH gate.
     * @param {string} csvText Raw CSV content (any GPS frequency).
     * @param {{lat:number, lon:number, rumbo?:number, anchoIzq?:number, anchoDer?:number}} metaGate FINISH gate.
     * @param {{baseCenterline?: Array<[number, number]>}} [options] Optional anchor centerline.
     */
    function parseTelemetryCsvForCircuit(csvText, metaGate, options) {
        const opts = options || {};
        if (!metaGate || !Number.isFinite(Number(metaGate.lat)) || !Number.isFinite(Number(metaGate.lon))) {
            throw new Error('Place the FINISH gate before importing a telemetry CSV.');
        }
        const frame = frameAt(Number(metaGate.lat), Number(metaGate.lon));
        const rows = withDerivedSpeed(readRows(csvText), frame);
        if (rows.length < MIN_LAP_ROWS) throw new Error('Not enough telemetry rows in the CSV file.');
        const baseLatLon = (opts.baseCenterline || []).map(toPair).filter(Boolean);
        const baseXY = baseLatLon.length >= 3 ? baseLatLon.map(([lat, lon]) => [frame.x(lon), frame.y(lat)]) : [];
        const baseCum = baseXY.length ? polylineLengths(baseXY) : [];
        const crossings = findCrossings(rows, frame, metaGate);
        if (crossings.length < 2) throw new Error('No complete laps detected at the FINISH gate.');
        const laps = buildLaps(rows, crossings);
        const cleanLaps = laps.filter(lap => lapProblem(lap, frame, baseXY, baseCum) === null);
        if (!cleanLaps.length) throw new Error('No clean laps found in the CSV file.');
        const anchorLatLon = baseLatLon.length >= 3 ? baseLatLon : anchorFromLap(cleanLaps[0], frame);
        const refinedXY = refineCenterline(anchorLatLon, cleanLaps, frame);
        const last = refinedXY[refinedXY.length - 1], first = refinedXY[0];
        if (Math.hypot(last[0] - first[0], last[1] - first[1]) >= MAX_CLOSURE_M) refinedXY[refinedXY.length - 1] = first.slice();
        const refinedCenterline = refinedXY.map(([x, y]) => [round(frame.lat(y), 1e7), round(frame.lon(x), 1e7)]);
        const duration = lap => lap[lap.length - 1].t - lap[0].t;
        const bestLap = cleanLaps.reduce((best, lap) => (duration(lap) < duration(best) ? lap : best));
        const bestLapMs = Math.round(duration(bestLap));
        const demoRows = [];
        cleanLaps.forEach(lap => { demoRows.push(...(demoRows.length ? lap.slice(1) : lap)); });
        return {
            cleanLapCount: cleanLaps.length,
            bestLapMs,
            refinedCenterline,
            demoPoints: buildPoints(demoRows, true),
            ghostPoints: buildPoints(bestLap, false)
        };
    }

    window.parseTelemetryCsvForCircuit = parseTelemetryCsvForCircuit;
})();



