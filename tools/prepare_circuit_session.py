#!/usr/bin/env python3
"""Extract and calibrate session artifacts from a raw telemetry CSV log.

Outputs (inside --out-dir):
  * refined_circuit.json : circuit JSON with the averaged, bounded centerline
  * demo_payload.json    : closed demo loop built from clean laps
  * ghost_payload.json   : best clean lap (bestOverall ghost)
"""
import argparse
import csv
import io
import json
import math
import os
import sys
import time

MAX_SHIFT_M = 3.5
MAX_CLOSURE_M = 1.0
MAX_DEMO_CLOSURE_M = 1.5
MAX_STOP_S = 5.0
MAX_OFFTRACK_M = 30.0
MIN_LAP_MS = 10000.0
STOP_SPEED_KMH = 5.0

COLUMN_ALIASES = {
    "time": ("time_ms", "timems", "t_ms", "tms", "time", "t", "timestamp", "rawtimems", "ts",
             "elapsedrealtimems", "timestamputc"),
    "lat": ("lat", "latitude", "gps_lat", "latitud"),
    "lon": ("lon", "lng", "longitude", "gps_lon", "longitud"),
    "speed": ("speedkmh", "speed_kmh", "speed", "speedkm", "spd", "vel", "v", "kmh"),
}
REQUIRED_COLUMNS = ("time", "lat", "lon", "speed")
PRESERVED_KEYS = ("boxesEntrada", "boxesSalida", "paddock")


class Frame:
    """Simple local tangent plane frame in meters."""

    def __init__(self, lat0, lon0):
        self.lat0 = lat0
        self.lon0 = lon0
        self.ky = 110540.0
        self.kx = 111320.0 * math.cos(math.radians(lat0))

    def x(self, lon):
        return (lon - self.lon0) * self.kx

    def y(self, lat):
        return (lat - self.lat0) * self.ky

    def lat(self, y):
        return self.lat0 + y / self.ky

    def lon(self, x):
        return self.lon0 + x / self.kx


def normalize_header(name):
    return "".join(ch for ch in name.strip().lower().replace("\ufeff", "") if ch.isalnum() or ch == "_")


def detect_columns(header):
    norm = [normalize_header(h) for h in header]
    mapping = {}
    for key, aliases in COLUMN_ALIASES.items():
        for idx, col in enumerate(norm):
            if col in aliases:
                mapping[key] = idx
                break
    return mapping


def read_rows(csv_path):
    rows = []
    with io.open(csv_path, encoding="utf-8-sig", newline="") as f:
        reader = csv.reader(f)
        try:
            first = next(reader)
        except StopIteration:
            return rows
        mapping = detect_columns(first)
        has_header = all(key in mapping for key in REQUIRED_COLUMNS)
        if has_header:
            data_iter = reader
            t_i, lat_i, lon_i, spd_i = (mapping[k] for k in REQUIRED_COLUMNS)
        else:
            data_iter = [first] + list(reader)
            t_i, lat_i, lon_i, spd_i = 0, 1, 2, 3
        for raw in data_iter:
            if len(raw) <= max(t_i, lat_i, lon_i, spd_i):
                continue
            try:
                rows.append({
                    "t": float(raw[t_i]),
                    "lat": float(raw[lat_i]),
                    "lon": float(raw[lon_i]),
                    "speed": float(raw[spd_i]),
                })
            except ValueError:
                continue
    rows.sort(key=lambda r: r["t"])
    return rows


def load_circuit(path):
    with io.open(path, encoding="utf-8") as f:
        doc = json.load(f)
    if isinstance(doc.get("geojson"), str):
        geo = json.loads(doc["geojson"])
        mode = "geojson-string"
    elif isinstance(doc.get("geojson"), dict):
        geo = doc["geojson"]
        mode = "geojson-dict"
    else:
        geo = doc
        mode = "plain"
    return doc, geo, mode


def collect_extras(*sources):
    """Collects pit/paddock geometry from the input document so it survives refinement."""
    extras = {}
    for src in sources:
        if isinstance(src, dict):
            for key in PRESERVED_KEYS:
                if key not in extras and key in src:
                    extras[key] = src[key]
    return extras


def polyline_lengths(points):
    cum = [0.0]
    for i in range(1, len(points)):
        dx = points[i][0] - points[i - 1][0]
        dy = points[i][1] - points[i - 1][1]
        cum.append(cum[-1] + math.hypot(dx, dy))
    return cum


def polyline_project(px, py, xy, cum):
    best_d2 = float("inf")
    best_s = 0.0
    for i in range(len(xy) - 1):
        ax, ay = xy[i]
        bx, by = xy[i + 1]
        sx, sy = bx - ax, by - ay
        len2 = sx * sx + sy * sy
        if len2 < 1e-9:
            continue
        u = max(0.0, min(1.0, ((px - ax) * sx + (py - ay) * sy) / len2))
        qx, qy = ax + u * sx, ay + u * sy
        d2 = (px - qx) ** 2 + (py - qy) ** 2
        if d2 < best_d2:
            best_d2 = d2
            best_s = cum[i] + u * (cum[i + 1] - cum[i])
    return best_s, math.sqrt(best_d2)


def gate_segment(gate, frame):
    gx, gy = frame.x(gate["lon"]), frame.y(gate["lat"])
    h = math.radians(gate.get("rumbo", 0.0))
    hx, hy = math.sin(h), math.cos(h)
    px, py = math.cos(h), -math.sin(h)
    left = float(gate.get("anchoIzq", 15.0))
    right = float(gate.get("anchoDer", 15.0))
    return (gx - px * left, gy - py * left), (gx + px * right, gy + py * right), (hx, hy)


def find_crossings(rows, frame, gate):
    (ax, ay), (bx, by), (hx, hy) = gate_segment(gate, frame)
    ex, ey = bx - ax, by - ay
    crossings = []
    for i in range(len(rows) - 1):
        p1x, p1y = frame.x(rows[i]["lon"]), frame.y(rows[i]["lat"])
        p2x, p2y = frame.x(rows[i + 1]["lon"]), frame.y(rows[i + 1]["lat"])
        dx, dy = p2x - p1x, p2y - p1y
        denom = dx * ey - dy * ex
        if abs(denom) < 1e-9:
            continue
        u = ((ax - p1x) * ey - (ay - p1y) * ex) / denom
        v = ((ax - p1x) * dy - (ay - p1y) * dx) / denom
        if 0.0 <= u <= 1.0 and 0.0 <= v <= 1.0:
            if dx * hx + dy * hy > 0.0:
                crossings.append(i + u)
    return crossings


def interpolate_row(rows, pos):
    i = int(math.floor(pos))
    i = max(0, min(i, len(rows) - 2))
    f = pos - i
    a, b = rows[i], rows[i + 1]
    return {
        "t": a["t"] + (b["t"] - a["t"]) * f,
        "lat": a["lat"] + (b["lat"] - a["lat"]) * f,
        "lon": a["lon"] + (b["lon"] - a["lon"]) * f,
        "speed": a["speed"] + (b["speed"] - a["speed"]) * f,
    }


def build_laps(rows, crossings):
    laps = []
    for k in range(len(crossings) - 1):
        p0, p1 = crossings[k], crossings[k + 1]
        i0, i1 = int(math.floor(p0)), int(math.floor(p1))
        lap = [interpolate_row(rows, p0)]
        for i in range(i0 + 1, i1 + 1):
            lap.append(rows[i])
        lap.append(interpolate_row(rows, p1))
        laps.append(lap)
    return laps


def lap_problem(lap, frame, base_xy, base_cum):
    if len(lap) < 10:
        return "too-short"
    duration = lap[-1]["t"] - lap[0]["t"]
    if duration < MIN_LAP_MS:
        return "short-time"
    stop_ms = 0.0
    for i in range(1, len(lap)):
        dt = lap[i]["t"] - lap[i - 1]["t"]
        if dt > MAX_STOP_S * 1000.0:
            return "time-gap"
        if lap[i]["speed"] < STOP_SPEED_KMH:
            stop_ms += dt
            if stop_ms > MAX_STOP_S * 1000.0:
                return "stopped"
        else:
            stop_ms = 0.0
    if base_xy:
        for r in lap:
            _, dist = polyline_project(frame.x(r["lon"]), frame.y(r["lat"]), base_xy, base_cum)
            if dist > MAX_OFFTRACK_M:
                return "off-track"
    return None


def build_points(lap, snap_close=False):
    pts = []
    prev_t = lap[0]["t"]
    for i, r in enumerate(lap):
        # Keep the native per-row dtMs from the telemetry log (no fixed-rate resampling).
        dt = 0.0 if i == 0 else r["t"] - prev_t
        dt = max(0.0, dt)
        prev_t = r["t"]
        pts.append([int(round(dt)), round(r["lat"], 7), round(r["lon"], 7), round(r["speed"], 2)])
    if snap_close and len(pts) >= 2:
        pts[-1][1] = pts[0][1]
        pts[-1][2] = pts[0][2]
    return pts


def refine_centerline(base_latlon, clean_laps, frame):
    base_xy = [(frame.x(lon), frame.y(lat)) for lat, lon in base_latlon]
    base_cum = polyline_lengths(base_xy)
    total = base_cum[-1] if base_cum else 0.0
    if total <= 0.0:
        return base_latlon
    acc = [[0.0, 0.0] for _ in base_latlon]
    for lap in clean_laps:
        lap_xy = [(frame.x(r["lon"]), frame.y(r["lat"])) for r in lap]
        lap_cum = polyline_lengths(lap_xy)
        lap_len = lap_cum[-1]
        if lap_len <= 0.0:
            continue
        seg = 0
        for k, s in enumerate(base_cum):
            target = lap_len * s / total
            while seg < len(lap_cum) - 2 and lap_cum[seg + 1] < target:
                seg += 1
            span = lap_cum[seg + 1] - lap_cum[seg]
            u = (target - lap_cum[seg]) / span if span > 1e-9 else 0.0
            ax, ay = lap_xy[seg]
            bx, by = lap_xy[seg + 1]
            acc[k][0] += ax + (bx - ax) * u
            acc[k][1] += ay + (by - ay) * u
    count = len(clean_laps)
    refined = []
    for k, (lat, lon) in enumerate(base_latlon):
        mx, my = acc[k][0] / count, acc[k][1] / count
        bx, by = base_xy[k]
        dx, dy = mx - bx, my - by
        shift = math.hypot(dx, dy)
        scale = MAX_SHIFT_M / shift if shift > MAX_SHIFT_M else 1.0
        refined.append([frame.lat(by + dy * scale), frame.lon(bx + dx * scale)])
    gap_m = math.hypot(frame.x(refined[-1][1]) - frame.x(refined[0][1]),
                       frame.y(refined[-1][0]) - frame.y(refined[0][0]))
    if gap_m >= MAX_CLOSURE_M:
        refined[-1] = refined[0]
    return refined


def main():
    parser = argparse.ArgumentParser(description="Prepare circuit demo/ghost payloads from a telemetry CSV.")
    parser.add_argument("--csv", required=True, help="Raw telemetry CSV log")
    parser.add_argument("--circuit-json", required=True, help="Base circuit JSON document")
    parser.add_argument("--out-dir", required=True, help="Directory for generated JSON files")
    parser.add_argument("--driver", default="", help="Driver name for the ghost payload")
    parser.add_argument("--car", default="", help="Car name for the ghost payload")
    args = parser.parse_args()

    rows = read_rows(args.csv)
    if len(rows) < 10:
        print("Not enough telemetry rows in CSV")
        return 1
    doc, geo, mode = load_circuit(args.circuit_json)
    extras = collect_extras(geo, doc)
    frame = Frame(geo["meta"]["lat"], geo["meta"]["lon"])

    base_latlon = [[p[0], p[1]] for p in geo.get("centerline") or []]
    base_xy = [(frame.x(lon), frame.y(lat)) for lat, lon in base_latlon] if len(base_latlon) >= 3 else []
    base_cum = polyline_lengths(base_xy) if base_xy else []

    crossings = find_crossings(rows, frame, geo["meta"])
    if len(crossings) < 2:
        print("No complete laps detected at the finish gate")
        return 1
    laps = build_laps(rows, crossings)
    clean_indices = []
    for idx, lap in enumerate(laps):
        problem = lap_problem(lap, frame, base_xy, base_cum)
        if problem:
            print(f"Lap {idx + 1}: discarded ({problem})")
        else:
            clean_indices.append(idx)
    if not clean_indices:
        print("No clean laps found")
        return 1
    clean_laps = [laps[i] for i in clean_indices]
    print(f"Clean laps: {[i + 1 for i in clean_indices]}")

    if len(base_latlon) >= 3:
        refined = refine_centerline(base_latlon, clean_laps, frame)
    else:
        refined = [[r["lat"], r["lon"]] for r in clean_laps[0]]
    geo["centerline"] = [[round(lat, 7), round(lon, 7)] for lat, lon in refined]
    geo["centerlineAuto"] = False
    for key, value in extras.items():
        geo[key] = value
    if mode == "geojson-string":
        doc["geojson"] = json.dumps(geo)
    elif mode == "geojson-dict":
        doc["geojson"] = geo
    else:
        doc = geo
    for key, value in extras.items():
        doc[key] = value

    demo_rows = []
    for lap in clean_laps:
        demo_rows.extend(lap if not demo_rows else lap[1:])
    now_ms = int(time.time() * 1000)
    demo_payload = {
        "updatedAt": now_ms,
        "hasRealDemo": True,
        "points": build_points(demo_rows, snap_close=True),
    }
    best_lap = min(clean_laps, key=lambda lap: lap[-1]["t"] - lap[0]["t"])
    best_ms = int(round(best_lap[-1]["t"] - best_lap[0]["t"]))
    ghost_payload = {
        "lapMs": best_ms,
        "driver": args.driver,
        "car": args.car,
        "updatedAt": now_ms,
        "points": build_points(best_lap),
    }

    os.makedirs(args.out_dir, exist_ok=True)
    outputs = {
        "refined_circuit.json": doc,
        "demo_payload.json": demo_payload,
        "ghost_payload.json": ghost_payload,
    }
    for name, payload in outputs.items():
        with io.open(os.path.join(args.out_dir, name), "w", encoding="utf-8") as f:
            json.dump(payload, f, indent=2)
        print(f"Wrote {os.path.join(args.out_dir, name)}")
    print(f"Best lap: {best_ms} ms")
    return 0


if __name__ == "__main__":
    sys.exit(main())
