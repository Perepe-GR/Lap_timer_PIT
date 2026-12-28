# Web Pit Wall UI Contract (`pit-panel/`)

## 1. Architecture & File Separation (No-Build Static Web)
- **Zero bundlers:** Pure HTML5 + Tailwind CSS + Vanilla ES6 JS modules (compatible with GitHub Pages and legacy pit tablets).
- **`index.html` (Structure only):** Must contain only semantic HTML markup, Tailwind utility classes, and `<script src="...">` imports. Zero inline `<script>` logic blocks (> 15 lines) or inline `style=""` attributes.
- **Modular JS boundaries (Single Responsibility):**
  - `panel-render.js`: Shared render helpers (`escapeHtml`, pending requests, accepted roster, circuit card preview); loaded first so every module can reuse them.
  - `app-core.js`: Firebase initialization, room/PIN auth, and root `/rooms/{roomCode}/` listeners.
  - `live-timing.js`: Live timing table rendering, stint alerts, driver messaging, and lap log.
  - `live-map.js`: Vector `<canvas>` live track blueprint and vehicle badges.
  - `circuit-editor.js`: Leaflet satellite editor and `/circuits/{slug}` sync.
- **Language:** All visible web UI labels, status tags, and code comments MUST be in English.

## 2. Color System & Telemetry Tokens (Tailwind Slate Dark)
- **App Background:** `#0f172a` (`bg-slate-900`) — solid matte background, no decorative background grids inside telemetry canvases.
- **Card / Panel Surface:** `#1e293b` (`bg-slate-800`) with `border border-slate-700 rounded-xl shadow-lg`.
- **Primary Text:** `#f1f5f9` (`text-slate-100`); Secondary/Muted labels: `#94a3b8` (`text-slate-400`).
- **Telemetry Semantic Accents:**
  - **On Track / Finish / Negative Delta:** Emerald `#34d399` (`text-emerald-400` / `bg-emerald-600`).
  - **Sector 1 / Pit Lane / Info:** Cyan `#38bdf8` (`text-sky-400` / `text-cyan-400`).
  - **Sector 2 / In Pit / Warning:** Amber `#fbbf24` (`text-amber-400`).
  - **Sector 3 / Best / Stint Target:** Violet `#a78bfa` (`text-purple-400`).
  - **Alert / Positive Delta / Critical:** Red `#f87171` / `#ef4444` (`text-red-400` / `bg-red-600`).
  - **Offline / No Signal (> 10s):** Slate `#64748b` (`text-slate-500`).

## 3. Component & Canvas Rules
- **Cards & Controls:** Compact headers (`text-base font-bold`), pill status badges (`rounded-full px-2.5 py-0.5 text-xs font-semibold`), and high-contrast buttons (`rounded-lg px-3 py-1.5 text-xs font-bold`).
- **Live Track Canvas (`liveTrackCanvas`):** Must auto-rotate and auto-fit bounding boxes (including `centerline`, gates, and `pitIn`/`pitOut`) with `devicePixelRatio` scaling, F1-style circular driver badges (`radius = 16px`), and perpendicular track gates.
- **DOM Isolation:** `live-map.js` (`<canvas>`) and `circuit-editor.js` (Leaflet) must never share DOM nodes or global mutable state.
