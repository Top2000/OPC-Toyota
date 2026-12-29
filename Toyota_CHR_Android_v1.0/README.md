# Toyota C-HR Editor — Android v1.0

Niezależna aplikacja diagnostyczna dla Toyota C-HR, rocznik 2024, 1.8 Hybrid (140 KM mocy systemowej, 2ZR-FXE, e-CVT — profil wersji europejskiej). Projekt wyprowadzony z Opel IPC Editor 2.2, bez poleceń producenta GM i bez modyfikowania repozytorium Opla. Identyfikator Android: `pl.chreditor.toyota`.

## Funkcje

- Bluetooth Classic SPP (sparowany adapter ELM327/STN), BLE z konfigurowalnymi 3 UUID; dodatkowo Web Serial w kompatybilnej przeglądarce PC w trybie odczytu.
- Automatyczne wykrywanie bitmaps standardowego Mode 01 (01 00, 01 20, 01 40). Aplikacja nie zakłada wsparcia wszystkich PID-ów.
- 18 standardowych danych + 1 wyliczenie: prędkość, obroty, temperatura płynu i oleju, napięcie modułu, poziom paliwa, MAP, BARO, temperatura dolotu i otoczenia, obciążenie, przepustnica, przepływ paliwa, MAF, czas od uruchomienia, PID 5B, korekty STFT/LTFT bank 1, szacunkowe chwilowe spalanie.
- Kafelki wybieralne, 1–3 kolumn, szybkie odpytywanie wybranych parametrów (cel 400–2500 ms według rodzaju; zakulisowe 4000 ms); grupowanie 2 PID na CAN po poprawnej odpowiedzi, powrót do zapytań pojedynczych przy niezgodności. Rzeczywista częstotliwość zależy od samochodu i adaptera. Wartości przedawnione i brak odpowiedzi nie są zastępowane fikcyjnymi danymi.
- Maksymalnie 2 automatyczne próby odzyskania połączenia podczas odczytu. Nie ponawia kasowania błędów automatycznie.
- Standardowy odczyt kodów emisji Mode 03/07/0A; kasowanie 04 przez natywny dialog i niezależną blokadę. Nie obejmuje wszystkich modułów Toyoty.
- Eksport CSV próbek, JSON sesji i DTC, lokalne ustawienia i JSON profilu; kopia/porównanie dostarczonych plików (maks. 16 MiB, nie odczyt pamięci sterownika).

## Wymagania i użycie

Android 8.0+ (API 26), Bluetooth, kompatybilny adapter. Na Android 12+ udziel zgody na urządzenia w pobliżu. Dla Classic sparuj adapter w ustawieniach telefonu; BLE skonfiguruj zgodnie z dokumentacją adaptera. Nie dobieraj UUID na chybił trafił. Instalacja APK rozwojowego poza sklepem może wymagać zezwolenia na instalację z danego źródła. Nie instaluj niezaufanych APK.

Na postoju z włączonym hamulcem i pozycją P podłącz adapter zgodnie z instrukcją, wybierz transport, połącz, uruchom odczyt. W trybie DEMO wartości są wyłącznie przykładowe. Zatrzymaj odczyt przed DTC. Nie używaj telefonu prowadząc.

Kasowanie: wyłącznie po usunięciu przyczyny usterki, zachowaniu raportu i potwierdzeniu **READY OFF (kontrolka zgaszona)**, P, hamulca postojowego, zapłonu ON i wyłączonego silnika. Hybryda może mieć zerowe obroty przy READY ON; aplikacja nie potrafi odczytać tego stanu, dlatego kierowca musi potwierdzić go w dialogu. Blokada wymaga aktualnego poprawnego skanu 03 na CAN, zgody oraz świeżych odpowiedzi 0 km/h / 0 obr/min; jedno użycie zgody. Kasowanie może usunąć freeze frame i zresetować monitory emisji; kody permanentne mogą pozostać. Jeśli nie możesz potwierdzić warunków, anuluj.

## Ograniczenia

PID 5B nosi w standardzie nazwę Hybrid Battery Pack Remaining Life. Nie utożsamiamy jego wartości z SOC ani SOH. Brak deklaracji 5B/5C oznacza brak pomiaru w aplikacji. Temperatura oleju 5C, przepływ paliwa 5E i inne dane zależą od ECU. Spalanie to 100 × l/h / km/h (od 5 km/h i przy aktualnych danych); nie jest pomiarem zużycia energii hybrydy. Przed rozbudową o rzeczywiste SOC, temperatury/napiecia modułów HV, prąd, moc rekuperacji i inne dane producenta trzeba potwierdzić protokół i dekodowanie na podstawie wiarygodnej dokumentacji i bezpiecznego odczytu. Brak kodowania, flashowania, zmiany przebiegu, obejścia zabezpieczeń, kasowania z dedykowanych modułów HV/ABS/SRS i Android Auto. Brak testu na fizycznym C-HR i telefonie. Nie jest to produkt Toyoty.

## Budowanie i testy

Otwórz folder w Android Studio z SDK 35, JDK 17+ i Gradle kompatybilnym z Android Gradle Plugin z `build.gradle`; wybierz build APK. Przygotowany APK został skompilowany z javac, aapt2 i d8 oraz podpisany osobnym certyfikatem rozwojowym. Nie ma klucza prywatnego w źródłach ani APK. Utrzymuj ten sam klucz przy późniejszych aktualizacjach lub odinstaluj wcześniejszy wariant (co usuwa lokalne ustawienia).

```sh
node test_self.js
node test_self.js --classic
node test_self.js --ble --no-oil --fallback
mkdir -p out
javac -d out TestDtcClearGuard.java app/src/main/java/pl/chreditor/toyota/{DtcClearGuard,ReadCommandPolicy}.java
java -cp out pl.chreditor.toyota.TestDtcClearGuard
```

Testy są symulacjami, nie dowodem zgodności fizycznego adaptera.

## Plan następnych testów

1. Zainstalować APK, potwierdzić typ adaptera i uprawnienia.
2. Na postoju wykonać krótki odczyt i wyeksportować sesję JSON oraz CSV, w szczególności listę obsługiwanych PID, opóźnienie i ewentualne rozłączenia.
3. Porównać 5C z wiarygodnym narzędziem; nie domniemywać znaczenia braku 5B lub 5C.
4. Najpierw tylko odczyt DTC. Nie kasować bez naprawy i potwierdzenia warunków.

Źródła techniczne: specyfikacja Toyota C-HR 1.8 Hybrid (Toyota Polska), instrukcja obsługi C-HR, SAE J1979 (standardowe identyfikatory OBD-II). Projekt zawiera wyłącznie standardowe odczyty, nie mapę prywatnych PID-ów Toyoty.
