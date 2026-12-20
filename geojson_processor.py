import json
import math
import os
import unicodedata
import urllib.request
import urllib.error

DB_URL = "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
API_KEY = "AIzaSyAapqxMCk3CYkccwhPCL_5h4pWjxtKozJg"
GEOJSON_PATH = "C:/Users/marta/OneDrive/Escritorio/circuits_seleccionats.geojson"

def sanitize_text(text):
    if not text:
        return ""
    nfkd = unicodedata.normalize('NFKD', text)
    return "".join([c for c in nfkd if not unicodedata.combining(c)])

def calculate_heading(lat1, lon1, lat2, lon2):
    dLon = math.radians(lon2 - lon1)
    y = math.sin(dLon) * math.cos(math.radians(lat2))
    x = math.cos(math.radians(lat1)) * math.sin(math.radians(lat2)) - \
        math.sin(math.radians(lat1)) * math.cos(math.radians(lat2)) * math.cos(dLon)
    brng = math.degrees(math.atan2(y, x))
    return (brng + 360) % 360

def process_geojson():
    if not os.path.exists(GEOJSON_PATH):
        print(f"[ERROR] GeoJSON file not found at {GEOJSON_PATH}")
        return

    with open(GEOJSON_PATH, "r", encoding="utf-8") as f:
        data = json.load(f)

    features = data.get("features", [])
    print(f"[INFO] Loaded {len(features)} features from GeoJSON.")

    circuits_processed = {}

    for feat in features:
        props = feat.get("properties", {})
        raw_name = props.get("name") or props.get("@id", "Unknown Circuit")
        name = sanitize_text(raw_name)
        geom = feat.get("geometry", {})
        g_type = geom.get("type")
        coords = geom.get("coordinates", [])

        if not coords:
            continue

        points = []
        if g_type == "Polygon":
            outer_ring = coords[0]
            for pt in outer_ring:
                points.append({"lat": pt[1], "lon": pt[0]})
        elif g_type == "LineString":
            for pt in coords:
                points.append({"lat": pt[1], "lon": pt[0]})
        elif g_type == "MultiPolygon":
            outer_ring = coords[0][0]
            for pt in outer_ring:
                points.append({"lat": pt[1], "lon": pt[0]})

        if len(points) < 2:
            continue

        finish_pt = points[0]
        next_pt = points[min(1, len(points) - 1)]
        heading = calculate_heading(finish_pt["lat"], finish_pt["lon"], next_pt["lat"], next_pt["lon"])

        sec1 = points[len(points) // 3] if len(points) > 3 else finish_pt
        sec2 = points[(2 * len(points)) // 3] if len(points) > 3 else finish_pt

        circuit_dict = {
            "nombre": name,
            "meta": {
                "lat": finish_pt["lat"],
                "lon": finish_pt["lon"],
                "rumbo": heading,
                "anchoIzq": 12.0,
                "anchoDer": 12.0
            },
            "sectores": [
                {"lat": sec1["lat"], "lon": sec1["lon"], "rumbo": heading},
                {"lat": sec2["lat"], "lon": sec2["lon"], "rumbo": heading}
            ],
            "centerline": [[p["lat"], p["lon"]] for p in points],
            "paddock": [[p["lat"], p["lon"]] for p in points[:min(10, len(points))]] if g_type == "Polygon" else []
        }

        safe_key = "".join(c if c.isalnum() else "_" for c in name.lower())
        circuits_processed[safe_key] = {
            "name": name,
            "signature": f"{safe_key}_v1",
            "sectorCount": 3,
            "updatedAt": 1710000000000,
            "geojson": json.dumps(circuit_dict, ensure_ascii=True)
        }

    print(f"[INFO] Successfully processed {len(circuits_processed)} valid circuits.")
    return circuits_processed

def authenticate():
    auth_url = f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}"
    req_data = json.dumps({"returnSecureToken": True}).encode("ascii")
    req = urllib.request.Request(auth_url, data=req_data, method="POST")
    req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req) as response:
            res_json = json.loads(response.read().decode("utf-8"))
            return res_json.get("idToken")
    except Exception as e:
        print(f"[AUTH ERROR] {e}")
        return None

def upload_all_to_firebase(circuits):
    token = authenticate()
    auth_param = f"?auth={token}" if token else ""

    for key, payload in circuits.items():
        url = f"{DB_URL}/circuits/{key}.json{auth_param}"
        data = json.dumps(payload).encode("ascii")
        req = urllib.request.Request(url, data=data, method="PUT")
        req.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(req) as response:
                print(f"[SYNC] Uploaded '{payload['name']}' -> HTTP {response.status}")
        except Exception as e:
            print(f"[ERROR] Failed to upload '{payload['name']}': {e}")

if __name__ == "__main__":
    print("Processing circuits from GeoJSON with ASCII sanitization...")
    circuits = process_geojson()
    if circuits:
        print(f"Uploading {len(circuits)} circuits to Firebase Realtime Database...")
        upload_all_to_firebase(circuits)
        print("All circuits processed and uploaded successfully!")
