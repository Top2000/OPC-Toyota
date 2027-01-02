# Toyota C-HR Editor — Android v1.1

Niezależna aplikacja diagnostyczna dla Toyota C-HR, rocznik 2024, 1.8 Hybrid (140 KM mocy systemowej, 2ZR-FXE, e-CVT — profil wersji europejskiej). Projekt wyprowadzony z Opel IPC Editor 2.2, bez poleceń producenta GM i bez modyfikowania repozytorium Opla. Identyfikator Android: `pl.chreditor.toyota`.

## Funkcje

- Bluetooth Classic SPP (sparowany adapter ELM327/STN), BLE z konfigurowalnymi 3 UUID; dodatkowo Web Serial w kompatybilnej przeglądarce PC w trybie odczytu.
- Automatyczne wykrywanie bitmaps standardowego Mode 01 (01 00, 01 20, 01 40). Aplikacja nie zakłada wsparcia wszystkich PID-ów.
- 18 standardowych danych + 1 wyliczenie: prędkość, obroty, temperatura płynu i oleju, napięcie modułu, poziom paliwa, MAP, BARO, temperatura dolotu i otoczenia, obciążenie, przepustnica, przepływ paliwa, MAF, czas od uruchomienia, PID 5B, korekty STFT/LTFT bank 1, szacunkowe chwilowe spalanie.
- Kafelki wybieralne, 1–3 kolumn. Domyślny tryb **Tylko wybrane kafelki** odpytuje wyłącznie ich obsługiwane PID (i zależności wyliczeń). Tryb **Wszystkie obsługiwane PID** udostępnia pełniejszy log; parametry w tle mają cel 8000 ms i uzyskują slot najpóźniej po czterech turach pierwszoplanowych, jeśli są gotowe do odpytania.
- Docelowy odstęp ponownego odpytywania dla wybranych PID: 200 ms (np. prędkość, RPM, MAF, STFT), 400 ms (5B), 600 ms (np. temperatura, napięcie), 1200 ms (pozostałe). Przerwa po odpowiedzi: 15 ms zamiast 35 ms. Jeden aktywny rozkaz ELM naraz; grupowanie dwóch PID na CAN i automatyczny fallback. Są to cele harmonogramu, nie gwarantowana częstotliwość.
- Przy niejednoznacznych odpowiedziach lub NO DATA konkretny PID dostaje adaptacyjną przerwę 1,5/3/6/12 s. Odczyt błędu magistrali lub utrata Bluetooth nadal uruchamia dotychczasowe odzyskiwanie. Wartości nieaktualne i brak danych nie są zastępowane fikcyjnymi danymi.
- Zapis próbki po poprawnych nowych odpowiedziach z minimalnym odstępem 250 ms, niezależny od pełnego cyklu parametrów; maks. 14400 próbek w pamięci. CSV zachowuje dotychczasowe kolumny i dopisuje wiek każdego pomiaru (ms) i zakres odczytu. Wiersze są migawkami asynchronicznych pomiarów, nie wszystkie PID są mierzone w tej samej chwili. Wiek i statystyki poprawnych odpowiedzi poszczególnych PID pomagają zmierzyć rzeczywistą częstotliwość.
- Maksymalnie 2 automatyczne próby odzyskania połączenia podczas odczytu. Nie ponawia kasowania błędów automatycznie.
- Standardowy odczyt kodów emisji Mode 03/07/0A; kasowanie 04 przez natywny dialog i niezależną blokadę. Nie obejmuje wszystkich modułów Toyoty.
- Eksport CSV próbek, JSON sesji i DTC, lokalne ustawienia i JSON profilu; kopia/porównanie dostarczonych plików (maks. 16 MiB, nie odczyt pamięci sterownika).

## Wymagania i użycie

Android 8.0+ (API 26), Bluetooth, kompatybilny adapter. Na Android 12+ udziel zgody na urządzenia w pobliżu. Dla Classic sparuj adapter w ustawieniach telefonu; BLE skonfiguruj zgodnie z dokumentacją adaptera. Nie dobieraj UUID na chybił trafił. Instalacja APK rozwojowego poza sklepem może wymagać zezwolenia na instalację z danego źródła. Nie instaluj niezaufanych APK.

Na postoju z włączonym hamulcem i pozycją P podłącz adapter zgodnie z instrukcją, wybierz transport, połącz, uruchom odczyt. W trybie DEMO wartości są wyłącznie przykładowe. Zatrzymaj odczyt przed DTC. Nie używaj telefonu prowadząc.

Kasowanie: wyłącznie po usunięciu przyczyny usterki, zachowaniu raportu i potwierdzeniu **READY OFF (kontrolka zgaszona)**, P, hamulca postojowego, zapłonu ON i wyłączonego silnika. Hybryda może mieć zerowe obroty przy READY ON; aplikacja nie potrafi odczytać tego stanu, dlatego kierowca musi potwierdzić go w dialogu. Blokada wymaga aktualnego poprawnego skanu 03 na CAN, zgody oraz świeżych odpowiedzi 0 km/h / 0 obr/min; jedno użycie zgody. Kasowanie może usunąć freeze frame i zresetować monitory emisji; kody permanentne mogą pozostać. Jeśli nie możesz potwierdzić warunków, anuluj.

## Ograniczenia

PID 5B nosi w standardzie nazwę Hybrid Battery Pack Remaining Life. Nie utożsamiamy jego wartości z SOC ani SOH. Brak deklaracji 5B/5C oznacza brak pomiaru w aplikacji. Temperatura oleju 5C, przepływ paliwa 5E i inne dane zależą od ECU. Spalanie to 100 × l/h / km/h (od 5 km/h i przy aktualnych danych); nie jest pomiarem zużycia energii hybrydy. Przed rozbudową o rzeczywiste SOC, temperatury/napiecia modułów HV, prąd, moc rekuperacji i inne dane producenta trzeba potwierdzić protokół i dekodowanie na podstawie wiarygodnej dokumentacji i bezpiecznego odczytu. Brak kodowania, flashowania, zmiany przebiegu, obejścia zabezpieczeń, kasowania z dedykowanych modułów HV/ABS/SRS i Android Auto. Wersja 1.0 była testowana przez użytkownika na C-HR; wersja 1.1 nie była jeszcze testowana fizycznie. Nie jest to produkt Toyoty.

## Budowanie i testy

Otwórz folder w Android Studio z SDK 35, JDK 17+ i Gradle kompatybilnym z Android Gradle Plugin z `build.gradle`; wybierz build APK. Przygotowany APK został skompilowany z javac, aapt2 i d8 oraz podpisany osobnym certyfikatem rozwojowym. Nie ma klucza prywatnego w źródłach ani APK. Wersja 1.1 ma ten sam identyfikator i certyfikat podpisu co 1.0, więc umożliwia aktualizację bez odinstalowywania. Utrzymuj ten sam klucz przy dalszych aktualizacjach.

```sh
node test_self.js
node test_self.js --classic
node test_self.js --ble --no-oil --fallback --missing-rpm
mkdir -p out
javac -d out TestDtcClearGuard.java app/src/main/java/pl/chreditor/toyota/{DtcClearGuard,ReadCommandPolicy}.java
java -cp out pl.chreditor.toyota.TestDtcClearGuard
```

Testy są symulacjami, nie dowodem zgodności fizycznego adaptera. Test porównawczy (8 sekund, sztuczne opóźnienie odpowiedzi 90 ms, cztery wybrane kafelki, pojedyncze zapytania po fallbacku, 11 obsługiwanych PID w modelu):
```sh
node test_self.js --classic --benchmark --fallback --source=../Toyota_CHR_Android_v1.0/app/src/main/assets/index.html
node test_self.js --classic --benchmark --fallback
```
W jednym przebiegu: v1.0 6 próbek i 14 zapytań prędkości; v1.1 25 próbek i 22 zapytania prędkości. Wyniki mogą nieznacznie różnić się między uruchomieniami. Częstotliwość próbek nie oznacza częstotliwości każdego PID.

Przykładowy log z pierwszych testów v1.0 miał średni interwał ok. 1,11 s. Nie można z samego CSV ustalić opóźnień poszczególnych zapytań, listy bitmap ani przyczyn pustych wartości. Nie zmieniono dekodowania PID na podstawie domysłów. Dla analizy brakujących danych potrzebny będzie eksport sesji JSON razem z CSV. Surowe logi użytkownika nie są częścią publicznego repozytorium.

## Plan następnych testów

1. Zaktualizować APK i potwierdzić typ adaptera i uprawnienia. Wybrać kilka obsługiwanych kafelków, np. prędkość, temperaturę płynu, przepływ powietrza, PID 5B. Nie zmieniono znaczenia PID 5B.
2. Na postoju wykonać krótki odczyt i wyeksportować sesję JSON oraz CSV, w szczególności listę obsługiwanych PID, opóźnienie i ewentualne rozłączenia.
3. Porównać 5C z wiarygodnym narzędziem; nie domniemywać znaczenia braku 5B lub 5C.
4. Najpierw tylko odczyt DTC. Nie kasować bez naprawy i potwierdzenia warunków.

Źródła techniczne: specyfikacja Toyota C-HR 1.8 Hybrid (Toyota Polska), instrukcja obsługi C-HR, SAE J1979 (standardowe identyfikatory OBD-II). Projekt zawiera wyłącznie standardowe odczyty, nie mapę prywatnych PID-ów Toyoty.
