# Auditoria de Qualitat i Regressió (QA)

Executa aquests passos en ordre i mostra un resum final:

1. **Control de línies (<= 200):** Executa a PowerShell:
   `Get-ChildItem -Path app\src -Recurse -Filter *.kt | ForEach-Object { $l = (Get-Content $_.FullName).Count; if ($l -gt 200) { "EXCEEDED ($l): $($_.FullName)" } }`
   Si algun fitxer supera les 200 línies, divideix-lo abans de continuar.

2. **Revisió del `git diff`:** Analitza tots els canvis pendents buscant memory leaks (Osmdroid/Firebase), bloquejos al fil principal a 25Hz o trencaments als esquemes JSON.

3. **Compilació i Tests:** Executa `.\gradlew.bat testDebugUnitTest assembleDebug` i verifica que compila sense errors.
