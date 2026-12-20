import json
import os
import urllib.request
import urllib.error

DB_URL = "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
API_KEY = "AIzaSyAapqxMCk3CYkccwhPCL_5h4pWjxtKozJg"

def validate_circuit(circuit_dict):
    errors = []
    warnings = []

    # 1. Name check
    if not circuit_dict.get("nombre") and not circuit_dict.get("name"):
        errors.append("Missing circuit name ('nombre' or 'name').")

    # 2. Finish gate check
    finish = circuit_dict.get("meta") or circuit_dict.get("finish")
    if not finish:
        errors.append("Missing finish gate ('meta' or 'finish').")
    else:
        if "lat" not in finish or "lon" not in finish:
            errors.append("Finish gate missing 'lat' or 'lon'.")
        if "rumbo" not in finish and "headingDeg" not in finish:
            warnings.append("Finish gate missing heading ('rumbo' or 'headingDeg'). Defaulting to 0.0.")

    # 3. Sectors check
    sectors = circuit_dict.get("sectores") or circuit_dict.get("sectors")
    if sectors is not None and not isinstance(sectors, list):
        errors.append("'sectores' must be a list.")

    # 4. Centerline check
    centerline = circuit_dict.get("centerline")
    if centerline and len(centerline) < 3:
        warnings.append("Centerline has fewer than 3 points. Track map rendering might be empty.")

    return errors, warnings

def generate_html_viewer(circuit_dict, output_filename="circuit_viewer.html"):
    finish = circuit_dict.get("meta") or circuit_dict.get("finish", {"lat": 0, "lon": 0})
    lat = finish.get("lat", 41.57)
    lon = finish.get("lon", 2.26)

    sectors = circuit_dict.get("sectores") or circuit_dict.get("sectors", [])
    pit_in = circuit_dict.get("boxesEntrada") or circuit_dict.get("pitIn")
    pit_out = circuit_dict.get("boxesSalida") or circuit_dict.get("pitOut")
    paddock = circuit_dict.get("paddock", [])
    centerline = circuit_dict.get("centerline", [])

    html = f"""<!DOCTYPE html>
<html>
<head>
    <title>LapTimer Circuit Inspector</title>
    <meta charset="utf-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
    <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
    <style>
        body {{ font-family: sans-serif; margin: 0; padding: 0; background: #0b0d10; color: #fff; }}
        #map {{ height: 80vh; width: 100%; }}
        .header {{ padding: 15px; background: #141820; border-bottom: 2px solid #c6f432; }}
        h1 {{ margin: 0; font-size: 20px; color: #c6f432; }}
        .info {{ padding: 10px 15px; font-size: 14px; background: #1e242b; }}
    </style>
</head>
<body>
    <div class="header">
        <h1>LapTimer Inspector: {circuit_dict.get('nombre') or circuit_dict.get('name', 'Circuit')}</h1>
    </div>
    <div id="map"></div>
    <div class="info" id="status">Loading map and geometry...</div>

    <script>
        var map = L.map('map').setView([{lat}, {lon}], 16);

        L.tileLayer('https://{{s}}.tile.openstreetmap.org/{{z}}/{{x}}/{{y}}.png', {{
            maxZoom: 19,
            attribution: '© OpenStreetMap'
        }}).addTo(map);

        var finishLat = {lat};
        var finishLon = {lon};
        L.marker([finishLat, finishLon]).addTo(map)
            .bindPopup("<b>FINISH LINE (Meta)</b>")
            .openPopup();

        var centerline = {json.dumps(centerline)};
        if (centerline.length > 0) {{
            var latLngs = centerline.map(pt => Array.isArray(pt) ? [pt[0], pt[1]] : [pt.lat, pt.lon]);
            L.polyline(latLngs, {{color: '#06b6d4', weight: 4}}).addTo(map);
        }}

        var sectors = {json.dumps(sectors)};
        sectors.forEach((s, idx) => {{
            L.circleMarker([s.lat, s.lon], {{color: '#f5a524', radius: 8}}).addTo(map)
                .bindPopup("Sector " + (idx + 1));
        }});

        var paddock = {json.dumps(paddock)};
        if (paddock.length >= 3) {{
            var padLngs = paddock.map(pt => Array.isArray(pt) ? [pt[0], pt[1]] : [pt.lat, pt.lon]);
            L.polygon(padLngs, {{color: '#e879f9', fillOpacity: 0.3}}).addTo(map)
                .bindPopup("Paddock");
        }}

        document.getElementById('status').innerText = "Inspection ready. Finish, sectors, centerline and paddock rendered successfully.";
    </script>
</body>
</html>
"""
    with open(output_filename, "w", encoding="utf-8") as f:
        f.write(html)
    print(f"[VIEWER] Interactive HTML inspection report generated: {output_filename}")

def authenticate():
    auth_url = f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}"
    req_data = json.dumps({"returnSecureToken": True}).encode("utf-8")
    req = urllib.request.Request(auth_url, data=req_data, method="POST")
    req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req) as response:
            res_json = json.loads(response.read().decode("utf-8"))
            return res_json.get("idToken")
    except Exception as e:
        print(f"[AUTH ERROR] {e}")
        return None

def upload_to_firebase(key, circuit_dict):
    token = authenticate()
    auth_param = f"?auth={token}" if token else ""
    url = f"{DB_URL}/circuits/{key}.json{auth_param}"

    wrapper = {
        "name": circuit_dict.get("nombre") or circuit_dict.get("name"),
        "signature": f"{key}_v1",
        "sectorCount": len(circuit_dict.get("sectores") or circuit_dict.get("sectors", [])) + 1,
        "updatedAt": 1710000000000,
        "geojson": json.dumps(circuit_dict)
    }

    data = json.dumps(wrapper).encode("utf-8")
    req = urllib.request.Request(url, data=data, method="PUT")
    req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req) as response:
            print(f"[FIREBASE] Successfully published circuit '{key}' to cloud -> HTTP {response.status}")
    except Exception as e:
        print(f"[FIREBASE ERROR] Failed to upload: {e}")

if __name__ == "__main__":
    import sys
    # Example test with a circuit dict
    sample_circuit = {
        "nombre": "Circuit de Barcelona-Catalunya",
        "meta": {
            "lat": 41.5701,
            "lon": 2.2608,
            "rumbo": 135.0,
            "anchoIzq": 15.0,
            "anchoDer": 15.0
        },
        "sectores": [
            {"lat": 41.5675, "lon": 2.2635, "rumbo": 220.0},
            {"lat": 41.5740, "lon": 2.2570, "rumbo": 45.0}
        ],
        "centerline": [
            [41.5701, 2.2608],
            [41.5685, 2.2620],
            [41.5675, 2.2635],
            [41.5715, 2.2595],
            [41.5740, 2.2570],
            [41.5701, 2.2608]
        ],
        "paddock": [
            [41.5695, 2.2615],
            [41.5705, 2.2625],
            [41.5698, 2.2632],
            [41.5688, 2.2622]
        ]
    }

    print("--- 1. VALIDATING CIRCUIT ---")
    errs, warns = validate_circuit(sample_circuit)
    for w in warns: print(f"[WARNING] {w}")
    if errs:
        for e in errs: print(f"[ERROR] {e}")
        print("Validation FAILED.")
    else:
        print("[PASS] Validation PASSED successfully!")

        print("\n--- 2. GENERATING VISUAL INSPECTION VIEWER ---")
        generate_html_viewer(sample_circuit, "catalunya_inspector.py.html")

        print("\n--- 3. PUBLISHING TO FIREBASE CLOUD ---")
        upload_to_firebase("catalunya", sample_circuit)
        print("Done!")
