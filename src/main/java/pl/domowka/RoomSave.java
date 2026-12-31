package pl.domowka;

import java.util.List;

/**
 * To, co wraca po wygaśnięciu serwera. Telefony trzymają zapis u siebie, zaszyfrowany (zob. SaveSeal).
 * life to chwila powstania pokoju w pamięci serwera, version rośnie z każdą zmianą: razem mówią, który zapis jest nowszy.
 */
record RoomSave(String code, long life, long version, long at, String host, String theme, boolean impostorKnows, List<Seat> players) {
    record Seat(String id, String token, String name, int score) {}

    boolean newerThan(RoomSave o) {
        return life != o.life ? life > o.life : version > o.version;
    }

    Seat find(String id) {
        return players.stream().filter(s -> s.id.equals(id)).findFirst().orElse(null);
    }

    boolean sameContent(RoomSave o) {
        return o != null && host.equals(o.host) && theme.equals(o.theme) && impostorKnows == o.impostorKnows && players.equals(o.players);
    }
}
