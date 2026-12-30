#!/usr/bin/env python3
"""Download and audit beta tester uploads stored in Firebase Realtime Database.

Reads /testers.json and /tester_uploads.json through the Firebase REST API, dumps every
upload to plain files under --out-dir and prints a per-tester diagnostic summary.

Standard library only: urllib.request, urllib.parse, json, csv, os, statistics, argparse,
datetime. No external pip dependencies.
"""
import argparse
import csv
import datetime
import json
import os
import statistics
import urllib.parse
import urllib.request

DEFAULT_DB_URL = "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
DEFAULT_OUT_DIR = "tester_logs"
IDENTITY_URL = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword"

ENV_FILE_NAME = ".env.admin"
TIME_ALIASES = ("elapsedrealtimems", "timestamputc", "time_ms", "timems", "time", "t", "ts", "timestamp")
DT_ALIASES = ("dtms", "dt_ms", "dt")
LAT_ALIASES = ("lat", "latitude", "gps_lat")
LON_ALIASES = ("lon", "lng", "longitude", "gps_lon")
KMH_ALIASES = ("kmh", "speedkmh", "speed_kmh", "speed", "speedkm")
SATS_ALIASES = ("sats", "satellites", "numsats")
HDOP_ALIASES = ("hdop", "hdopm")
SOURCE_ALIASES = ("source", "gpssource")
NO_FIX_DIAGNOSIS = "NO FIX: 0 valid coordinates (check outdoor sky view or baudRate)"


def load_env_file(path):
    """Parses KEY=VALUE lines from an env file, ignoring blanks and comments."""
    values = {}
    if not os.path.isfile(path):
        return values
    try:
        with open(path, "r", encoding="utf-8-sig") as handle:
            for line in handle:
                line = line.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                key, value = line.split("=", 1)
                key = key.strip()
                value = value.strip().strip('"').strip("'")
                if key:
                    values[key] = value
    except OSError:
        return values
    return values


def resolve_config(args):
    """Resolves credentials with precedence: CLI arg > environment > tools/.env.admin."""
    script_dir = os.path.dirname(os.path.abspath(__file__))
    env_values = load_env_file(os.path.join(script_dir, ENV_FILE_NAME))

    def pick(cli_value, env_key):
        if cli_value:
            return cli_value
        env_or_file = os.environ.get(env_key) or env_values.get(env_key) or ""
        return env_or_file.strip()

    return {
        "api_key": pick(args.api_key, "FB_API_KEY"),
        "email": pick(args.email, "FB_ADMIN_EMAIL"),
        "password": pick(args.password, "FB_ADMIN_PASSWORD"),
        "db_url": (args.db_url or os.environ.get("FB_DB_URL") or env_values.get("FB_DB_URL")
                   or DEFAULT_DB_URL).strip().rstrip("/"),
        "out_dir": args.out_dir or DEFAULT_OUT_DIR,
    }


def http_get_json(url, timeout=30):
    req = urllib.request.Request(url, headers={"Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        body = resp.read().decode("utf-8")
    return json.loads(body) if body.strip() else None


def sign_in(api_key, email, password):
    query = urllib.parse.urlencode({"key": api_key})
    payload = json.dumps({
        "email": email, "password": password, "returnSecureToken": True,
    }).encode("utf-8")
    req = urllib.request.Request(
        IDENTITY_URL + "?" + query,
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))["idToken"]


def to_float(value):
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def normalize(name):
    return "".join(ch for ch in name.strip().lower().replace("\ufeff", "") if ch.isalnum() or ch == "_")


def find_col(header, aliases):
    for alias in aliases:
        if alias in header:
            return header.index(alias)
    return -1


def percentile(sorted_values, pct):
    if not sorted_values:
        return 0.0
    idx = int(round((pct / 100.0) * (len(sorted_values) - 1)))
    idx = max(0, min(idx, len(sorted_values) - 1))
    return sorted_values[idx]


def parse_telemetry_rows(csv_text):
    """Returns (header_indices, data_rows) or (None, []) when unparseable."""
    if not csv_text:
        return None, []
    rows = list(csv.reader(csv_text.splitlines()))
    if not rows:
        return None, []
    header = [normalize(h) for h in rows[0]]
    if find_col(header, LAT_ALIASES) < 0:
        header = ["elapsedrealtimems", "timestamputc", "lat", "lon", "kmh", "sats",
                  "hdop", "accuracymeters", "glong", "glat", "gvert", "source"]
        data_rows = rows
    else:
        data_rows = rows[1:]
    indices = {
        "time": find_col(header, TIME_ALIASES),
        "dt": find_col(header, DT_ALIASES),
        "lat": find_col(header, LAT_ALIASES),
        "lon": find_col(header, LON_ALIASES),
        "kmh": find_col(header, KMH_ALIASES),
        "sats": find_col(header, SATS_ALIASES),
        "hdop": find_col(header, HDOP_ALIASES),
        "source": find_col(header, SOURCE_ALIASES),
    }
    if indices["lat"] < 0 or indices["lon"] < 0:
        return None, []
    return indices, data_rows


def cell(row, idx):
    return row[idx] if 0 <= idx < len(row) else None


def analyze_telemetry(csv_text):
    """Computes GPS rate/fix statistics from a telemetryCsv string."""
    stats = {
        "total_rows": 0, "valid_rows": 0, "no_fix_rows": 0, "duration_s": 0.0,
        "median_dt_ms": 0.0, "hz": 0.0, "p95_dt_ms": 0.0, "gaps": 0,
        "sats_median": None, "sats_min": None, "hdop_median": None, "hdop_max": None,
        "kmh_max": None, "source": None,
    }
    indices, data_rows = parse_telemetry_rows(csv_text)
    if indices is None:
        stats["diagnosis"] = diagnose(stats)
        return stats

    dts, sats, hdops, kmhs, times = [], [], [], [], []
    sources = []
    prev_time = None
    for raw in data_rows:
        if not raw:
            continue
        stats["total_rows"] += 1
        lat = to_float(cell(raw, indices["lat"]))
        lon = to_float(cell(raw, indices["lon"]))
        if lat is None or lon is None or abs(lat) < 1e-9:
            stats["no_fix_rows"] += 1
            prev_time = None
            continue
        stats["valid_rows"] += 1

        src = cell(raw, indices["source"])
        if src is not None:
            src = src.strip()
            if src and src not in sources:
                sources.append(src)

        t_val = to_float(cell(raw, indices["time"]))
        if t_val is not None:
            times.append(t_val)
        dt_val = to_float(cell(raw, indices["dt"]))
        if dt_val is None and t_val is not None and prev_time is not None:
            dt_val = t_val - prev_time
        if t_val is not None:
            prev_time = t_val
        if dt_val is not None and dt_val > 0:
            dts.append(dt_val)

        if indices["kmh"] >= 0:
            v = to_float(cell(raw, indices["kmh"]))
            if v is not None:
                kmhs.append(v)
        if indices["sats"] >= 0:
            v = to_float(cell(raw, indices["sats"]))
            if v is not None:
                sats.append(v)
        if indices["hdop"] >= 0:
            v = to_float(cell(raw, indices["hdop"]))
            if v is not None:
                hdops.append(v)

    if sources:
        stats["source"] = "/".join(sources)
    if len(times) >= 2:
        stats["duration_s"] = round((max(times) - min(times)) / 1000.0, 2)
    if dts:
        median_dt = statistics.median(dts)
        stats["median_dt_ms"] = round(median_dt, 2)
        stats["hz"] = round(1000.0 / median_dt, 2) if median_dt > 0 else 0.0
        stats["p95_dt_ms"] = round(percentile(sorted(dts), 95), 2)
        stats["gaps"] = sum(1 for d in dts if d > 2.5 * median_dt)
    if sats:
        stats["sats_median"] = round(statistics.median(sats), 1)
        stats["sats_min"] = round(min(sats), 1)
    if hdops:
        stats["hdop_median"] = round(statistics.median(hdops), 2)
        stats["hdop_max"] = round(max(hdops), 2)
    if kmhs:
        stats["kmh_max"] = round(max(kmhs), 1)
    stats["diagnosis"] = diagnose(stats)
    return stats


def diagnose(stats):
    if stats["valid_rows"] == 0:
        return NO_FIX_DIAGNOSIS
    hz = stats["hz"]
    if hz <= 0:
        return "WARNING: no timestamps (check telemetry logger output)"
    hz_rounded = int(round(hz))
    notes = []
    if hz < 5:
        notes.append("WARNING: Running at %d Hz (check UBX/NMEA rate config)" % hz_rounded)
    elif hz <= 40:
        notes.append("OK: %d Hz stable" % hz_rounded)
    else:
        notes.append("WARNING: Unexpected high rate %.0f Hz (duplicate timestamps?)" % hz)
    if stats["sats_median"] is not None and stats["sats_median"] < 6:
        notes.append("LOW SATS: median %.0f (check sky view)" % stats["sats_median"])
    if stats["hdop_max"] is not None and stats["hdop_max"] > 3.0:
        notes.append("POOR HDOP: max %.1f" % stats["hdop_max"])
    if stats["gaps"] > 0:
        notes.append("GAPS: %d dt spikes > 2.5x median" % stats["gaps"])
    return "; ".join(notes)


def safe_name(value):
    text = str(value or "unknown").strip()
    kept = [ch if (ch.isalnum() or ch in "@._-") else "_" for ch in text]
    return "".join(kept) or "unknown"


def format_created(ms):
    """Formats epoch milliseconds as UTC date-time using datetime."""
    try:
        seconds = float(ms) / 1000.0
    except (TypeError, ValueError):
        return "-"
    if seconds <= 0:
        return "-"
    try:
        stamp = datetime.datetime.fromtimestamp(seconds, datetime.timezone.utc)
    except (OverflowError, OSError, ValueError):
        return "-"
    return stamp.strftime("%Y-%m-%d %H:%M UTC")


def save_upload(out_dir, tester_label, upload, uid, upload_id):
    """Writes telemetry/events/meta files for one upload and returns its meta record."""
    telemetry_csv = upload.get("telemetryCsv") or ""
    events_csv = upload.get("eventsCsv") or ""
    folder = os.path.join(out_dir, safe_name(tester_label))
    os.makedirs(folder, exist_ok=True)
    tel_path = os.path.join(folder, "%s_telemetry.csv" % upload_id)
    evt_path = os.path.join(folder, "%s_events.csv" % upload_id)
    meta_path = os.path.join(folder, "%s_meta.json" % upload_id)
    with open(tel_path, "w", encoding="utf-8", newline="") as handle:
        handle.write(telemetry_csv)
    with open(evt_path, "w", encoding="utf-8", newline="") as handle:
        handle.write(events_csv)

    stats = analyze_telemetry(telemetry_csv)
    meta = {
        "uid": uid,
        "tester": tester_label,
        "uploadId": upload_id,
        "createdAt": upload.get("createdAt"),
        "createdAtUtc": format_created(upload.get("createdAt")),
        "appVersion": upload.get("appVersion"),
        "deviceModel": upload.get("deviceModel"),
        "gpsSource": upload.get("gpsSource"),
        "baudRate": upload.get("baudRate"),
        "circuit": upload.get("circuit"),
        "lapsCount": upload.get("lapsCount"),
        "telemetryFile": tel_path,
        "eventsFile": evt_path,
        "stats": stats,
        "diagnosis": stats.get("diagnosis", ""),
    }
    with open(meta_path, "w", encoding="utf-8") as handle:
        json.dump(meta, handle, indent=2)
    return meta


def sort_key(record):
    try:
        return float(record.get("createdAt") or 0)
    except (TypeError, ValueError):
        return 0.0


def format_stat(value, fmt):
    return "-" if value is None else fmt % value


def print_summary(records):
    by_tester = {}
    for record in records:
        by_tester.setdefault(str(record["tester"]), []).append(record)

    print("")
    print("=" * 100)
    print("TESTER UPLOAD AUDIT  (%d uploads, %d testers)" % (len(records), len(by_tester)))
    print("=" * 100)

    for tester in sorted(by_tester):
        entries = sorted(by_tester[tester], key=sort_key, reverse=True)
        latest = entries[0]
        device = latest.get("deviceModel") or "?"
        gps = latest.get("gpsSource") or "?"
        baud = latest.get("baudRate")
        gps_label = "%s%s" % (gps, (" @%s" % baud) if baud else "")
        print("")
        print("TESTER: %s" % tester)
        print("  Device: %s | GPS: %s | Uploads: %d" % (device, gps_label, len(entries)))
        header = "  %-19s %-22s %-14s %6s %6s %5s %6s %7s %3s %5s %7s  %s" % (
            "CREATED", "UPLOAD_ID", "CIRCUIT", "ROWS", "DUR_s", "Hz", "P95ms", "GAPS",
            "LAP", "SATmd", "HDOPmx", "DIAGNOSIS")
        print(header)
        print("  " + "-" * (len(header) - 2))
        for record in entries:
            s = record["stats"]
            print("  %-19s %-22s %-14s %6d %6.1f %5.1f %6.0f %7d %3s %5s %7s  %s" % (
                format_created(record.get("createdAt")),
                str(record["uploadId"])[:22],
                str(record.get("circuit") or "-")[:14],
                s["valid_rows"],
                s["duration_s"],
                s["hz"],
                s["p95_dt_ms"],
                s["gaps"],
                str(record.get("lapsCount") if record.get("lapsCount") is not None else "-"),
                format_stat(s["sats_median"], "%.0f"),
                format_stat(s["hdop_max"], "%.1f"),
                record.get("diagnosis") or "-",
            ))
            print("      Source=%s | kmhMax=%s | satsMin=%s | noFixRows=%d | app=%s" % (
                s.get("source") or "-",
                format_stat(s["kmh_max"], "%.0f"),
                format_stat(s["sats_min"], "%.0f"),
                s["no_fix_rows"],
                record.get("appVersion") or "?",
            ))


def main():
    parser = argparse.ArgumentParser(description="Audit Firebase tester uploads (telemetry diagnostics).")
    parser.add_argument("--api-key", default="", help="Firebase Web API key (or FB_API_KEY)")
    parser.add_argument("--email", default="", help="Admin account email (or FB_ADMIN_EMAIL)")
    parser.add_argument("--password", default="", help="Admin account password (or FB_ADMIN_PASSWORD)")
    parser.add_argument("--db-url", default="", help="Realtime Database base URL (or FB_DB_URL)")
    parser.add_argument("--out-dir", default=DEFAULT_OUT_DIR, help="Directory for downloaded CSV/meta files")
    args = parser.parse_args()

    cfg = resolve_config(args)
    if not (cfg["api_key"] and cfg["email"] and cfg["password"]):
        print("ERROR: missing Firebase credentials. Provide %s or --api-key/--email/--password."
              % ENV_FILE_NAME)
        return 1

    token = sign_in(cfg["api_key"], cfg["email"], cfg["password"])
    auth = "?" + urllib.parse.urlencode({"auth": token})
    db_url = cfg["db_url"]

    testers = http_get_json(db_url + "/testers.json" + auth) or {}
    uploads = http_get_json(db_url + "/tester_uploads.json" + auth) or {}
    print("Testers: %d | Uploader branches: %d" % (len(testers), len(uploads)))

    records = []
    for uid, per_uid in uploads.items():
        if not isinstance(per_uid, dict):
            continue
        tester_info = testers.get(uid) if isinstance(testers.get(uid), dict) else {}
        label = tester_info.get("email") or tester_info.get("name") or uid
        for upload_id, upload in per_uid.items():
            if not isinstance(upload, dict):
                continue
            records.append(save_upload(cfg["out_dir"], label, upload, uid, upload_id))

    if not records:
        print("No uploads found under /tester_uploads.")
        return 0

    print_summary(records)
    print("")
    print("Saved %d uploads to %s" % (len(records), os.path.abspath(cfg["out_dir"])))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
