# Toyota C-HR Editor

Niezależna aplikacja diagnostyczna OBD-II dla Toyota C-HR 2024, 1.8 Hybrid, 140 KM · 2ZR-FXE · e-CVT (profil wersji europejskiej). Projekt rozwijany na podstawie Opel IPC Editor 2.2, w odrębnym repozytorium.

## Android v1.1 – aktualna wersja (2027-01-02)

- [Instalator APK](Toyota_CHR_Editor_Android_v1.1.apk) (Android 8.0+)
- [Kod źródłowy](Toyota_CHR_Android_v1.1/)
- [Archiwum źródeł ZIP](Toyota_CHR_Editor_Android_v1.1_source.zip)
- [Informacje o kompilacji i testach](Toyota_CHR_Editor_Android_v1.1_BUILD_INFO.txt)
- [Instrukcja, zakres i ograniczenia](Toyota_CHR_Android_v1.1/README.md)
- [Lista zmian](Toyota_CHR_Android_v1.1/CHANGELOG.md)

Priorytet wybranych kafelków, opcjonalny pełny odczyt, krótsze przerwy, adaptacyjny backoff dla PID bez danych. CSV: docelowy interwał migawek 250 ms, dodatkowe kolumny wieku pomiaru. Test symulowany na identycznym opóźnieniu odpowiedzi: 6 → 25 zapisanych próbek w 8 s, 14 → 22 zapytania prędkości. Rzeczywista częstotliwość zależy od adaptera i ECU. APK używa tego samego certyfikatu i identyfikatora pakietu co 1.0. Test fizyczny wersji 1.1 pozostaje do wykonania.

## Android v1.0 – archiwum

- [Instalator APK](Toyota_CHR_Editor_Android_v1.0.apk) (Android 8.0+)
- [Kod źródłowy](Toyota_CHR_Android_v1.0/)
- [Archiwum źródeł ZIP](Toyota_CHR_Editor_Android_v1.0_source.zip)
- [Informacje o kompilacji i testach](Toyota_CHR_Editor_Android_v1.0_BUILD_INFO.txt)
- [Instrukcja, zakres i ograniczenia](Toyota_CHR_Android_v1.0/README.md)

Bluetooth Classic/BLE, wybieralne kafelki, optymalizacja zapytań i odzyskiwanie połączenia, odczyt i kontrolowane kasowanie standardowych DTC emisji, eksport CSV/JSON.

Wyniki testów symulowanych: PASS. Brak testu na fizycznym samochodzie i telefonie. Dostępność PID zależy od ECU. PID 5B to niepotwierdzony jako SOC/SOH parametr standardowy dotyczący akumulatora hybrydowego. Nie ma kodowania sterowników, dedykowanej diagnostyki HV/ABS/SRS ani Android Auto. Aplikacja nie określa stanu READY; kasowanie wymaga potwierdzenia READY OFF i pozostałych warunków opisanych w instrukcji. Nie używać telefonu podczas prowadzenia.

APK podpisano certyfikatem rozwojowym. Klucz prywatny nie jest publikowany. Projekt nie jest produktem Toyota.
