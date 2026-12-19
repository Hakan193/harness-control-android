Messen und Profil erzeugen (Harness Control 0.9.5). Nur auf einem Rechner mit freiem RAM (>= 10 GB available).
1. Einen Emulator (Android 14, 1080x2340, 450 dpi) starten, warten bis `adb shell getprop sys.boot_completed` = 1.
2. App-Zustand herstellen (angemeldet, langer Chat als letzter Chat), dann:
   ./gradlew -PhcMacro=true :macrobenchmark:connectedBenchmarkAndroidTest
   Ergebnis: macrobenchmark/build/outputs/connected_android_test_additional_output/ (*.json, Perzentile je Metrik).
3. Profil: Test ProfilGenerator095 fahren; die Regeln liegen danach auf dem Geraet unter
   /sdcard/Android/media/io.harnesscontrol.macro/ (baseline-prof.txt) bzw. in additional_output; nach app/src/main/baseline-prof.txt kopieren (ersetzt die Handregeln).
Die App-Variante "benchmark" (app/build.gradle.kts) ist die Release-Variante mit Debug-Signatur und profileable (app/src/benchmark/AndroidManifest.xml); das Release-Manifest bleibt unberuehrt.
