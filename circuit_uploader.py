import json
import urllib.request
import urllib.error

DB_URL = "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
API_KEY = "AIzaSyAapqxMCk3CYkccwhPCL_5h4pWjxtKozJg"

# Corrected precise coordinates for Circuit de Barcelona-Catalunya (Montmeló)
CIRCUITS = {
    "catalunya": {
        "name": "Circuit de Barcelona-Catalunya",
        "signature": "catalunya_v2",
        "sectorCount": 3,
        "updatedAt": 1710000000000,
        "geojson": json.dumps({
            "nombre": "Circuit de Barcelona-Catalunya",
            "meta": {
                "lat": 41.570100,
                "lon": 2.260800,
                "rumbo": 135.0,
                "anchoIzq": 15.0,
                "anchoDer": 15.0
            },
            "sectores": [
                {
                    "lat": 41.567500,
                    "lon": 2.263500,
                    "rumbo": 220.0,
                    "anchoIzq": 12.0,
                    "anchoDer": 12.0
                },
                {
                    "lat": 41.574000,
                    "lon": 2.257000,
                    "rumbo": 45.0,
                    "anchoIzq": 12.0,
                    "anchoDer": 12.0
                }
            ],
            "boxesEntrada": {
                "lat": 41.568500,
                "lon": 2.262000,
                "rumbo": 135.0,
                "anchoIzq": 10.0,
                "anchoDer": 10.0
            },
            "boxesSalida": {
                "lat": 41.571500,
                "lon": 2.259500,
                "rumbo": 135.0,
                "anchoIzq": 10.0,
                "anchoDer": 10.0
            },
            "paddock": [
                [41.5695, 2.2615],
                [41.5705, 2.2625],
                [41.5698, 2.2632],
                [41.5688, 2.2622]
            ]
        })
    }
}

def get_auth_token():
    auth_url = f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}"
    req_data = json.dumps({"returnSecureToken": True}).encode("utf-8")
    req = urllib.request.Request(auth_url, data=req_data, method="POST")
    req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req) as response:
            res_json = json.loads(response.read().decode("utf-8"))
            token = res_json.get("idToken")
            print(f"[AUTH] Successfully authenticated anonymously. UID: {res_json.get('localId')}")
            return token
    except Exception as e:
        print(f"[AUTH ERROR] Failed to authenticate: {e}")
        return None

def upload_circuit(key, circuit_data, token):
    auth_param = f"?auth={token}" if token else ""
    url = f"{DB_URL}/circuits/{key}.json{auth_param}"
    data = json.dumps(circuit_data).encode("utf-8")
    req = urllib.request.Request(url, data=data, method="PUT")
    req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req) as response:
            print(f"[SUCCESS] Uploaded circuit '{key}' -> HTTP {response.status}")
    except urllib.error.HTTPError as e:
        print(f"[ERROR] Failed to upload '{key}': HTTP {e.code} - {e.reason}")
    except Exception as e:
        print(f"[ERROR] Failed to upload '{key}': {e}")

if __name__ == "__main__":
    print("Authenticating with Firebase Auth...")
    token = get_auth_token()
    if token:
        print("Uploading corrected Circuit de Barcelona-Catalunya to Firebase Realtime Database...")
        for key, circuit in CIRCUITS.items():
            upload_circuit(key, circuit, token)
        print("Done!")
    else:
        print("Aborting upload due to auth failure.")
