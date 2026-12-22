# RaceLab Rules (SSD)
- Hard limit: Kotlin files MUST stay <= 200 lines. Split immediately if exceeded.
- Read only files explicitly mentioned with `@` unless strictly required.
- Contracts: `ui_contract.md` (Android UI 100% English, monospace telemetry, `ThemeManager` tokens), `CONTRATO-PANEL.md` & `firebase/database.rules.json` (`/rooms/{roomCode}/`, regex `^[a-zA-Z0-9 ]{6,15}$` team, `^[0-9]{4,6}$` PIN SHA-256+salt).
- GPS 25Hz (`UsbSerialManager.kt`, `engine/`): Never block UI thread. Preserve `DemoCircuit.kt` compatibility.

- Always respond in Catalan or Spanish (kepp code, coments,m and Android UI strings in English).

- NEVER paste code blocks in chat. ALWAYS apply changes directly to disk using write_to_file or replace_in_file in small chunks.
- Web Pit Wall (pit-panel/): Strictly follow pit-panel/WEB_UI_CONTRACT.md (no inline JS in index.html, Slate dark telemetry palette).
