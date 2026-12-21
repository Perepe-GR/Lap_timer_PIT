# RaceLab App — Regles d'Arquitectura i Desenvolupament (SSD)

## 1. Restricció Crítica de Mida
- **Límit estricte:** Cap fitxer `.kt` pot superar les **200 línies**.
- Si una modificació fa créixer un fitxer per sobre de 200 línies, divideix-lo immediatament per responsabilitat única abans de tancar la tasca. Mai facis "corta y pega" cec.

## 2. Contractes i Documentació Base
Abans de modificar codi, consulta els contractes corresponents a l'arrel del repo:
- `PROJECT_MAP.md`: Mapa de mòduls i dependències.
- `ui_contract.md` i `docs/DISENO.md`: Textos de UI Android 100% en anglès, font Monospace per a telemetria i tokens dinàmics via `ThemeManager`.
- `CONTRATO-PANEL.md` i `firebase/database.rules.json`: Esquema de nodes `/rooms/{roomCode}/`, validació Regex (`^[a-zA-Z0-9 ]{6,15}$` equip, `^[0-9]{4,6}$` PIN amb SHA-256 + salt) i sincronització amb `pit-panel/`.

## 3. Enginyeria de Precisió (SSD)
- **Hardware & GPS 25Hz (`UsbSerialManager.kt`, `engine/`):** No bloquegis mai el fil principal (UI thread) en el processament NMEA/UBX. Valida estats límit (cold/warm start, desconnexió USB-C).
- **Regressió:** Després de qualsevol canvi al motor o a la UI, verifica que el mode Demo (`DemoCircuit.kt`, `DemoSource.kt`) segueix operatiu.
