# Contrato TÃ©cnico: ComunicaciÃ³n App Android â‡„ Panel Pit Web (`CONTRATO-PANEL.md` - V2.10.0)

Este documento define el protocolo entre la app Android `LapTimer` (V2.10.0) y el panel pit web (Pit Wall): rutas de Firebase Realtime Database, estructura de datos JSON, ciclos de vida, sincronizaciÃ³n offline, autenticaciÃ³n anÃ³nima, validaciones estrictas y roles. El panel debe implementarse estrictamente segÃºn este contrato.

---

## 1. VersiÃ³n

- **VersiÃ³n de la app:** `"V2.10.0"` (`versionName` en `app/build.gradle.kts`).
- **Campo de versiÃ³n:** los payloads `live`, `laps` y `races` incluyen obligatoriamente `"version": "V2.10.0"`.
- **Independencia del panel:** el panel web (`pit-panel/index.html`) opera sobre este contrato de sincronizaciÃ³n.

---

## 2. Firebase

### 2.1 RaÃ­z y compatibilidad

- **URL de Realtime Database:** `https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app` (configurable en `NetSettings.dbUrl`).
- **RaÃ­z principal:** `/rooms/{roomCode}/` (donde `roomCode` coincide con el identificador del equipo en mayÃºsculas).
- **Compatibilidad histÃ³rica:** el panel web soporta autenticaciÃ³n dual contra `/rooms/{roomCode}/meta` y fallback a `/teams/{teamCode}` para admitir mÃºltiples sesiones concurrentes de Crew Chief.

### 2.2 AutenticaciÃ³n y Seguridad

- **MÃ©todo:** autenticaciÃ³n anÃ³nima de Firebase Auth (`signInAnonymously()`), tanto en la app como en el panel web, inicializada tempranamente mediante `LapTimerApplication`.
- **Peticiones REST:** cada peticiÃ³n aÃ±ade el token de acceso como parÃ¡metro `?auth=<idToken>` (obtenido mediante `getIdToken(true)`).
- **ValidaciÃ³n de Identificador de Equipo (`ValidationUtils`):**
  - Regex estricta: `^[a-zA-Z0-9 ]{6,15}$` (6 a 15 caracteres alfanumÃ©ricos y espacios, sin caracteres especiales ni sÃ­mbolos).
- **ValidaciÃ³n de PIN (`ValidationUtils`):**
  - Regex estricta: `^[0-9]{4,6}$` (4 a 6 dÃ­gitos numÃ©ricos).
- **CriptografÃ­a (`SecurityUtils`):**
  - Sal aleatoria de 16 bytes generada con `SecureRandom`.
  - Hash seguro calculado con `SHA-256(salt + pin.trim())` almacenado en `meta/pinHash` y `meta/salt`.

### 2.3 Rutas y Permisos

| Ruta | Escritura | Lectura | PropÃ³sito |
| --- | --- | --- | --- |
| `meta` | App (al crear la sala) | Panel y app | Metadatos de la sala, `leaderUid`, `pinHash` y `salt` |
| `devices/{deviceUid}` | App / Servidor | Panel y app | Estado en tiempo real del hardware (`deviceName`, `status`, `lastSeenTs`) |
| `members/{uid}` | App y panel (al unirse) | Panel y app | Miembros activos con rol (`pilot` o `crew_chief`) |
| `requests/{deviceUid}` | App (piloto) / Panel (jefe) | Panel y app | Solicitudes de acceso indexadas por `deviceUid` |
| `pending/{deviceUid}` | App (piloto) / Panel (jefe) | Panel y app | Cola de solicitudes pendientes de aprobaciÃ³n |
| `instructions` | Panel (crew_chief) | App (piloto) | Instrucciones tÃ¡cticas en directo para el cockpit |
| `session` | App | Panel | Estado de la sesiÃ³n (tiempos, banderas) |
| `strategy` | App / Panel | Panel y app | ConfiguraciÃ³n de stints y paradas en boxes |
| `pilots/{pilotId}` | App / Panel | Panel y app | Estado del piloto (`READY`, `ON_TRACK`, `RESTING`) |
| `stints/{stintId}` | App | Panel | Historial y planificaciÃ³n de stints |
| `live/{carId}` | App (periÃ³dico) | Panel | TelemetrÃ­a en vivo del vehÃ­culo |
| `laps/{carId}/{lapKey}` | App (vuelta hecha) | Panel | Vueltas completadas con parciales de sector |
| `inbox/{carId}/{messageKey}` | Panel (crew_chief) | App | Mensajes dirigidos a un coche especÃ­fico |
| `cmd/{carId}` | Panel (crew_chief) | App | Comandos de cambio de piloto o parada |
| `races/{carId}/{raceId}` | App (fin carrera) | Panel | Resumen general de la carrera |

---

## 3. Estructura de Datos (JSON)

### A. Solicitudes de Pilotos (`requests/{deviceUid}`)

Para evitar condiciones de carrera y duplicidades entre mÃºltiples dispositivos, cada solicitud se indexa por el `deviceUid` Ãºnico del dispositivo:
- **Ruta:** `/rooms/{roomCode}/requests/{deviceUid}`
- **Campos:**
  - `id` (String): ID de piloto.
  - `name` (String): Nombre del piloto.
  - `uid` (String): `deviceUid` autenticado.
  - `status` (String): `"PENDING"`, `"ACCEPTED"` o `"REJECTED"`.
  - `requestedAt` (Long): Timestamp en milisegundos.
- **Ejemplo:**
```json
{
  "id": "driver_42",
  "name": "Carlos Sainz",
  "uid": "q8A7s6D5f4G3h2J1k",
  "status": "PENDING",
  "requestedAt": 1772745600000
}
```

### B. Instrucciones TÃ¡cticas del Pit (`instructions`)

- **Ruta:** `/rooms/{roomCode}/instructions` (mÃ©todo: `PUT` / `set`)
- **Campos:**
  - `text` / `message` (String): Mensaje tÃ¡ctico para la cabina (ej. `"Box esta vuelta / Ahorrar neumÃ¡ticos"`).
  - `timestamp` / `t` (Long): Timestamp del envÃ­o.

### C. Estado en Vivo del Coche (`live/{carId}`)

- **Ruta:** `/rooms/{roomCode}/live/{carId}`
- **Campos:**
  - `version` (String): `"V2.10.0"`.
  - `car` (String): Nombre del coche (ej. `"GR86"`).
  - `driver` (String): Nombre del piloto actual.
  - `zone` (String): `"track"`, `"pit"` o `"paddock"`.
  - `lat` (Double), `lon` (Double), `kmh` (Int), `lap` (Int), `timeMs` (Long), `bestMs` (Long, nullable), `bat` (Int, porcentaje baterÃ­a 0-100), `stint` (Int), `t` (Long).
- **Ejemplo:**
```json
  "version": "V2.10.0",
{
  "car": "GR86",
  "driver": "Driver 1",
  "zone": "track",
  "lat": 41.3851,
  "lon": 2.1734,
  "kmh": 125,
  "lap": 4,
  "timeMs": 74210,
  "bestMs": 72000,
  "bat": 88,
  "stint": 1,
  "t": 1772745600000
}
```

### D. Registro de Vuelta (`laps/{carId}/{lapKey}`)

  - `version` (String): `"V2.10.0"`.
- **Ruta:** `/rooms/{roomCode}/laps/{carId}/{lapKey}` (`lapKey` = `"L" + timestamp`)
- **Campos:**
  - `n` (Int), `ms` (Long), `k` (Int), `d` (String), `st` (Int), `sectorsComplete` (Boolean), `sectors` (Object), `t` (Long).
  "version": "V2.10.0",
- **Ejemplo:**
```json
{
  "n": 3,
  "ms": 72450,
  "k": 0,
  "d": "Driver 1",
  "st": 1,
  "sectorsComplete": true,
  "sectors": { "1": 24100, "2": 29800, "3": 18550 },
  "t": 1772745672450
}
```

---

## 4. Resiliencia y Comportamiento Offline

1. **Persistencia Local (`setPersistenceEnabled(true)`):** Habilitada globalmente en `LapTimerApplication`. Las consultas y escrituras se confirman en disco local antes de enviarse al socket.
2. **Cola de Vueltas (`pendingLaps`):** Encolado thread-safe en memoria (hasta 300 vueltas).
3. **Flushing AutomÃ¡tico:** SincronizaciÃ³n transparente en segundo plano mediante `TelemetrySyncWorker` cuando el dispositivo recupera conexiÃ³n de datos tras atravesar zonas de sombra de cobertura.
4. **Panel Web (.info/connected):** El panel pit detecta caÃ­das y reconexiones en tiempo real actualizando dinÃ¡micamente el badge de estado y rearmando los listeners sin requerir recargar la pÃ¡gina.
