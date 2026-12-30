# Czujnik Ruchu BT05 (Android)

Prosta aplikacja na Androida (8.0+) odbierająca alerty ruchu z modułu **BT05 / MLT-BT05 (BLE, usługa `FFE0` / `FFE1`)** w tle i wyświetlająca prawdziwe systemowe powiadomienia z dźwiękiem oraz wibracją.

## Sposób 1: Zbuduj APK na GitHubie (bez instalowania Android Studio)

1. Załóż konto na https://github.com i utwórz nowe repozytorium (np. `czujnik-ruchu-bt05`).
2. Wypchnij zawartość tego folderu do repozytorium (ważne: razem z ukrytym folderem `.github/workflows/build-apk.yml`).
3. Wejdź w zakładkę **Actions** w repozytorium → otwórz najnowszy przebieg **Build APK** → po ok. 2 minutach pobierz artefakt **`czujnik-ruchu-bt05-apk`**.
4. Rozpakuj `.zip`, wyślij **`app-debug.apk`** na telefon i zainstaluj.

## Sposób 2: Zbuduj APK lokalnie w Android Studio

1. Otwórz ten folder w **Android Studio**.
2. Poczekaj na synchronizację Gradle.
3. Wybierz **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## Po instalacji na telefonie

1. Najpierw zamknij/rozłącz *Serial Bluetooth Terminal* (moduł BLE obsługuje 1 połączenie naraz).
2. Otwórz **Czujnik Ruchu BT05**, kliknij **Połącz z BT05** i zezwól na uprawnienia Bluetooth oraz powiadomienia.
3. Aby aplikacja działała niezawodnie przy wygaszonym ekranie, ustaw w telefonie: **Ustawienia → Aplikacje → Czujnik Ruchu BT05 → Bateria → Bez ograniczeń**.
