# Domówka

Gry imprezowe na telefony: pokoje z kodem i QR, wspólna punktacja, siedem gier. Hasła i pytania wymyśla w trakcie gry model AI.

## Uruchomienie na imprezę

1. Potrzebna jest Java 17 lub nowsza (`java -version`).
2. Wejdź na https://console.groq.com/keys, załóż darmowe konto i utwórz klucz.
3. Skopiuj `ai.properties.przyklad` jako `ai.properties` i wklej klucz w miejsce `TU_WKLEJ_KLUCZ`. Nikomu nie wysyłaj tego pliku.
4. Uruchom `start.bat` (Windows) albo `./start.sh` (Mac, Linux). Jeśli zapora zapyta o zgodę, zezwól na dostęp w sieciach prywatnych.
5. Otwórz http://localhost:8080 i załóż pokój. Goście, w tej samej sieci Wi-Fi, skanują kod QR z ekranu.

Chcesz prowadzić z telefonu? Wejdź na nim pod adres, który program wypisał po starcie, i tam załóż pokój. Komputer musi tylko być włączony i nie zasypiać.

Telefony nie mogą się połączyć? Najczęściej winna jest zapora, sieć Wi-Fi dla gości (izoluje urządzenia) albo VPN na komputerze. Gdy QR pokazuje zły adres, ustaw właściwy: `PUBLIC_URL=http://192.168.1.10:8080`.

## W internecie, bez domowego Wi-Fi (Render.com, za darmo)

1. Załóż konto na https://render.com przez GitHuba (karta nie jest potrzebna).
2. Otwórz https://render.com/deploy?repo=https://github.com/BSzostak/TogetherWePlayGameService i zaloguj się.
3. W polu `AI_KEY` wklej klucz Groq (sam klucz wpisuj tylko tam, nigdy do repozytorium) i zatwierdź. Po zbudowaniu dostaniesz adres `https://….onrender.com`.

Pokój czeka na graczy 4 godziny od ostatniej aktywności, także gdy wszyscy zamkną stronę: program sam pilnuje, żeby darmowy serwer w tym czasie nie zasnął (`keepAwake` w `RoomSocketHandler`). Bez otwartych pokojów serwer zasypia po 15 minutach i budzi się przy wejściu na stronę, co trwa około minuty. Render może też czasem sam zrestartować darmowy serwer. Gracze i punkty wtedy wracają: każdy telefon trzyma zaszyfrowany zapis pokoju (do 12 godzin) i oddaje go serwerowi przy ponownym połączeniu. Przepada tylko trwająca runda. Klucz szyfrujący powstaje z `AI_KEY` albo z `SAVE_SECRET`. Nową wersję z GitHuba wdraża przycisk Manual Deploy, Deploy latest commit. Uruchamia program od nowa i przerywa trwającą rundę.

## Zasady

- **Zgadnij, czym jestem** (od 2 osób): jedna osoba opowiada o haśle, reszta wysyła odpowiedzi, które widzi tylko ona. Można też zgadywać na głos: osoba z hasłem dotyka wtedy imienia tego, kto odgadł. Dostaje on punkt i kolej przechodzi dalej.
- **Impostor** (od 3): jedna osoba ma inne hasło. Głosowanie co rundę, aż do złapania. Punkt za trafny głos w ostatniej rundzie, a impostor dostaje punkt za każdą przetrwaną. Następnego impostora losujemy, częściej spośród osób, które były nim najrzadziej. Jawna kolejka by go zdradzała.
- **Kto to napisał?** (od 3): wszyscy anonimowo odpowiadają na pytanie, potem zgadują autora każdej odpowiedzi. Punkt za trafienie, 2 punkty dla autora, którego nikt nie odgadł.
- **5 sekund** (od 3): jedna osoba czyta kategorię i włącza czas, druga wymienia 3 rzeczy, reszta głosuje. Remis zalicza.
- **Kalambury rysunkowe** (od 2): jedna osoba rysuje przez półtorej minuty, reszta wpisuje odpowiedzi albo zgaduje na głos, a rysujący zaznacza, kto odgadł. Kto pierwszy odgadnie, dostaje punkt, a drugi dostaje rysujący.
- **Mniej więcej** (od 2): obiekty tworzą rząd od najmniejszego do największego. Każdy wstawia nowy obiekt w wybrane miejsce, punkt za dobre.
- **Tykająca bomba** (od 2): kto ma bombę, mówi na głos jedną rzecz z kategorii i podaje ją dalej. Wybucha po losowych 20–60 sekundach. Punkt dostają wszyscy oprócz tej osoby, u której wybuchła.

## AI

Program prosi o porcję kart naraz i dorabia kolejne w tle. Gdy model nie odpowiada albo skończy się limit, przez minutę używa listy zapasowej (`src/main/resources/zapas`) i próbuje ponownie. Każdy dostawca z API zgodnym z OpenAI zadziała, przykłady dla Mistrala i lokalnej Ollamy są w `ai.properties.przyklad`.

## Dla programisty

Java 17, Spring Boot, WebSocket. Stan jest w pamięci, a po restarcie pokoje wracają z zapisów na telefonach (`RoomSave`). Frontend to Preact bez kroku budowania.

    mvn package                      # testy i target/domowka.jar
    java -jar target/domowka.jar

- `Room`: gracze i ustawienia, `RoomSocketHandler`: połączenia, `game/*`: zasady gier, `ai/*`: generowanie kart.
- Nowa gra: klasa dziedzicząca po `Game`, wpis w `GameKind`, plik w `zapas/` i widok w `static/app.js`.
- Inny hosting: `Dockerfile`, zmienne `AI_KEY` i `PORT`. Musi działać dokładnie jedna instancja.
