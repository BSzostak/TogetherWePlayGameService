package pl.domowka.game;

import pl.domowka.Room;
import pl.domowka.UserError;

import java.util.function.Function;

/** Lista gier. Nowa gra to klasa dziedzicząca po Game, wpis tutaj, plik zapas/{id}.txt i widok w static/app.js. */
public enum GameKind {
    GUESS("guess", 2, true, GuessGame::new, """
            Gra „Zgadnij, czym jestem”: jedna osoba opowiada o haśle, nie wymawiając go, a reszta zgaduje. \
            Pole a: hasło, 1–3 słowa w mianowniku (rzecz, zwierzę, postać, zawód, miejsce albo sytuacja), \
            które każdy dorosły Polak zna i da się o nim ciekawie opowiadać. Pole b: krótka kategoria. \
            Najlepsze są hasła z charakterem, np. „teściowa”, „odkurzacz”, „autobus nocny”, „Adam Małysz”, „grzybobranie”. \
            Unikaj nazw ulic, muzeów i urzędów. Wymieszaj łatwe i trudniejsze."""),
    IMPOSTOR("impostor", 3, true, ImpostorGame::new, """
            Gra „Impostor”: wszyscy dostają hasło z pola a, a jedna osoba hasło z pola b. Każdy mówi coś o swoim haśle, \
            a grupa szuka osoby z innym hasłem. Oba hasła to rzeczowniki, 1–2 słowa, z tej samej kategorii, \
            na tyle podobne, że wiele zdań pasuje do obu, ale wyraźnie różne (np. sauna i solarium, Shrek i Hulk). \
            Wpisuj samo hasło, bez dopisków typu „serial”. Nie dawaj synonimów ani przeciwieństw."""),
    AUTHOR("author", 3, false, AuthorGame::new, """
            Gra „Kto to napisał?”: wszyscy anonimowo odpowiadają na to samo pytanie, a potem zgadują autorów odpowiedzi. \
            Pole a: krótkie pytanie osobiste albo zdanie do dokończenia, do 90 znaków, na które da się odpowiedzieć \
            jednym zdaniem i które wywołuje śmieszne, różne u każdego historie. Pytanie musi pasować do każdej osoby \
            w grupie, także bez kota, dzieci czy prawa jazdy. Nie zdradzaj płci: żadnych form typu „dostałeś”, „zrobiłaś”, \
            „byłeś”. Pisz w czasie teraźniejszym albo bezosobowo, np. „Najgorszy prezent, jaki zdarzyło Ci się dostać?”, \
            „Jaki talent bez żadnego zastosowania posiadasz?”, „Czego nie potrafisz, choć wszyscy myślą, że to umiesz?”. \
            Pole b zostaw puste."""),
    FIVE("five", 3, false, FiveGame::new, """
            Gra „5 sekund”: gracz ma 5 sekund, żeby wymienić 3 rzeczy z kategorii. \
            Pole a: dokończenie zdania „Wymień 3…”, bez słów „wymień” i „3”, zaczęte małą literą, do 70 znaków. \
            Forma ma pasować po liczbie 3, np. „rzeczy, których nie mówi się teściowej”, „polskie rzeki”, \
            „powody, żeby wcześniej wyjść z imprezy”. \
            Wymieszaj proste i absurdalne. Pole b zostaw puste."""),
    BOMB("bomb", 2, false, BombGame::new, """
            Gra „Tykająca bomba”: gracze po kolei, w pośpiechu, mówią na głos po jednej rzeczy z kategorii. \
            Pole a: kategoria w mianowniku liczby mnogiej, zaczęta małą literą, do 50 znaków \
            (np. „rzeczy, które są w lodówce”, „dodatki do pizzy”, „powody spóźnienia”). \
            Każdy dorosły musi od ręki podać do niej co najmniej 15 różnych odpowiedzi. \
            Pisz krótko, najlepiej 1–4 słowa, i nie zaczynaj każdej od „…, które”. Wymieszaj proste i zabawne. Pole b zostaw puste."""),
    DRAW("draw", 2, true, DrawGame::new, """
            Gra „Kalambury rysunkowe”: jedna osoba rysuje hasło palcem na telefonie, a reszta wpisuje, co to jest. \
            Pole a: hasło, 1–2 słowa w mianowniku, konkretna rzecz, zwierzę, postać, miejsce albo prosta czynność, \
            którą da się narysować w minutę bez liter i cyfr (np. „bałwan”, „kot na dachu”, „wędkarz”). \
            Bez pojęć abstrakcyjnych i nazwisk. Pole b: krótka kategoria. Wymieszaj łatwe i trudniejsze."""),
    SCALE("scale", 2, true, 3, 2, """
            {"karty":[{"a":"...","b":"...","obiekty":[{"n":"...","w":1.5}]}]}.""", ScaleGame::new, """
            Gra „Mniej więcej”: gracze układają obiekty od najmniejszej do największej wartości jednej cechy. \
            Karta to jedna seria. Pole a: cecha, krótko (np. „Ile waży”, „Najwyższa prędkość”, „Jak długo żyje”). \
            Pole b: jednostka (np. „kg”, „km/h”, „lat”), jedna dla całej serii. Pole obiekty: dokładnie 8 obiektów, \
            n to nazwa po polsku, w to wartość jako sama liczba w tej jednostce. Wartości mają być prawdziwe i dobrze Ci znane; \
            gdy nie masz pewności, wybierz inny obiekt. Muszą wyraźnie się różnić, o co najmniej 20%. \
            Mieszaj obiekty oczywiste z zaskakującymi. Nie używaj dat ani lat powstania. Każda karta ma inną cechę.""");

    public final String id;
    public final int minPlayers;
    public final boolean twoFields;
    /** Ile kart naraz zamawiamy u AI i przy ilu zostałych zamawiamy kolejne. */
    public final int batch;
    public final int refillBelow;
    public final String jsonFormat;
    public final String aiInstructions;
    private final Function<Room, Game> factory;

    GameKind(String id, int minPlayers, boolean twoFields, Function<Room, Game> factory, String aiInstructions) {
        this(id, minPlayers, twoFields, 20, 6, """
                {"karty":[{"a":"...","b":"..."}]}.""", factory, aiInstructions);
    }

    GameKind(String id, int minPlayers, boolean twoFields, int batch, int refillBelow, String jsonFormat,
             Function<Room, Game> factory, String aiInstructions) {
        this.batch = batch;
        this.refillBelow = refillBelow;
        this.jsonFormat = jsonFormat;
        this.id = id;
        this.minPlayers = minPlayers;
        this.twoFields = twoFields;
        this.factory = factory;
        this.aiInstructions = aiInstructions;
    }

    public Game create(Room room) {
        return factory.apply(room);
    }

    public static GameKind of(String id) {
        for (GameKind k : values()) if (k.id.equals(id)) return k;
        throw new UserError("Nie znam takiej gry.");
    }
}
