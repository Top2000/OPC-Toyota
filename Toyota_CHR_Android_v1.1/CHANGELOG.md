# v1.1 – 2027-01-02

- Domyślny, wydajny tryb tylko wybranych kafelków, opcjonalny pełny odczyt.
- Jeden rozkaz naraz; odstęp 15 ms; priorytety 200/400/600/1200 ms; tło 8000 ms.
- Rosnące odstępy po braku prawidłowej odpowiedzi danego PID; brak mylenia tego z zerową wartością lub awarią Bluetooth. Prawdziwe błędy komunikacji dalej podlegają procedurze odzyskiwania.
- Eksport z interwałem docelowym 250 ms i indywidualnym wiekiem pomiaru; statystyki per PID w JSON.
- Aktualizacja mogła zachować dotychczasowe kafelki i ustawienia: ten sam identyfikator pakietu i certyfikat APK.
- Nie zmieniono natywnej listy komend ani zabezpieczeń kasowania DTC. Nie dodano niepotwierdzonych PID producenta.
