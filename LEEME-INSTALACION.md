# Guía de Instalación y Configuración - v2.6.1

## Requisitos del Sistema
- Android 8.0+ (API 26+)
- Permisos: GPS, Almacenamiento, Internet, Instalación de paquetes (`REQUEST_INSTALL_PACKAGES`)
- Espacio mínimo: 50MB

## Instalación y Actualización
1. **App Principal**:
   - Descargar el APK desde las releases de GitHub.
   - **Actualización automática**: La app comprueba automáticamente en segundo plano si hay nuevas versiones publicadas en GitHub y permite descargarlas e instalarlas directament des de la pròpia app.
   - Instalar en el dispositivo Android.

2. **Panel Web (Pit Crew)**:
   - Desplegar el contenido de `pit-panel` en GitHub Pages o hosting estático
   - Configurar la URL de Firebase Realtime Database

## Novedades v2.6.1
- **Sistema d'Actualització Automàtica des de GitHub Releases** (`GitHubUpdater.kt`): comprovació en segon pla, descàrrega i instal·lació segura d'APK.
- **Interfície d'Usuari 100% en Anglès** (English UI)
- **Autoautorització USB transparent** per a antenes u-blox i lectors sèrie (sense diàlegs permisos pop-up)
- **Cronòmetre progressiu de boxes** des de 0.0s amb fons groc pampalluga i canvi a verd automàtic en complir el temps mínim
- **Freqüència dinàmica GPS suavitzada i estable**
- **Refactorització modular completa** (tots els fitxers <= 200 línies, tolerància màxima fins a 220 línies)
