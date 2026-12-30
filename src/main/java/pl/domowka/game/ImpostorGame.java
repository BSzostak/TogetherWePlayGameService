package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import pl.domowka.UserError;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/** Impostor: jedna osoba ma inne hasło, grupa głosuje co rundę, aż ją wskaże. */
class ImpostorGame extends Game {
    /** Gracze obecni przy rozdaniu. Kto dołączy później, czeka na następne. */
    private final List<Player> dealt = new ArrayList<>();
    private final Map<String, String> votes = new LinkedHashMap<>();
    private final Map<String, Integer> timesImpostor = new HashMap<>();
    private Player impostor;
    private Player starter;
    private int round;
    private boolean revealed;
    private boolean caught;
    private boolean swapped;
    private Map<String, Object> lastVote;

    ImpostorGame(Room room) {
        super(room, GameKind.IMPOSTOR);
    }

    @Override
    public void start() {
        deal();
    }

    private void deal() {
        nextTurn();
        dealt.clear();
        dealt.addAll(room.players);
        votes.clear();
        lastVote = null;
        revealed = caught = false;
        round = 1;
        swapped = ThreadLocalRandom.current().nextBoolean();
        impostor = pickImpostor();
        timesImpostor.merge(impostor.id, 1, Integer::sum);
        starter = dealt.get(ThreadLocalRandom.current().nextInt(dealt.size()));
        drawCard(c -> { });
    }

    /** Losuje z naciskiem na osoby, które były impostorem najrzadziej. Jawna kolejka zdradzałaby impostora. */
    private Player pickImpostor() {
        double total = dealt.stream().mapToDouble(this::weight).sum();
        double r = ThreadLocalRandom.current().nextDouble(total);
        for (Player p : dealt) if ((r -= weight(p)) < 0) return p;
        return dealt.get(dealt.size() - 1);
    }

    private double weight(Player p) {
        int least = dealt.stream().mapToInt(o -> timesImpostor.getOrDefault(o.id, 0)).min().orElse(0);
        return Math.pow(0.15, timesImpostor.getOrDefault(p.id, 0) - least);
    }

    @Override
    protected void act(Player p, String action, JsonNode data) {
        switch (action) {
            case "vote" -> {
                Player target = room.find(data.path("id").asString(""));
                if (revealed || card == null || target == null || target == p || !dealt.contains(p) || !dealt.contains(target)) return;
                votes.put(p.id, target.id);
                countIfComplete();
            }
            case "closeVote" -> {
                requireHost(p);
                if (revealed) return;
                if (votes.isEmpty()) throw new UserError("Nikt jeszcze nie zagłosował.");
                count();
            }
            case "giveUp" -> {
                requireHost(p);
                if (!revealed && card != null) reveal(false);
            }
            case "next" -> {
                requireHost(p);
                if (revealed) deal();
            }
            default -> { }
        }
    }

    private void countIfComplete() {
        if (!votes.isEmpty() && votes.size() == dealt.size()) count();
    }

    private void count() {
        Map<String, Long> tally = votes.values().stream().collect(Collectors.groupingBy(id -> id, Collectors.counting()));
        long max = tally.values().stream().mapToLong(n -> n).max().orElse(0);
        List<String> top = tally.keySet().stream().filter(id -> tally.get(id) == max).toList();
        Map<String, Object> result = new HashMap<>();
        result.put("accused", top.size() == 1 ? nameOf(top.get(0)) : null);
        result.put("votes", votes.entrySet().stream()
                .map(e -> Map.of("from", nameOf(e.getKey()), "to", nameOf(e.getValue()))).toList());
        lastVote = result;
        if (top.size() == 1 && top.get(0).equals(impostor.id)) {
            dealt.stream().filter(p -> impostor.id.equals(votes.get(p.id))).forEach(p -> p.score++);
            reveal(true);
        } else {
            nextTurn();
            round++;
            votes.clear();
            starter = dealt.get((dealt.indexOf(starter) + 1) % dealt.size());
        }
    }

    /** Punkty impostora dopiero teraz: wcześniej tabela wyników by go zdradziła. */
    private void reveal(boolean wasCaught) {
        nextTurn();
        impostor.score += round - 1;
        revealed = true;
        caught = wasCaught;
    }

    @Override
    public void onLeave(Player gone, Player successor) {
        if (revealed || !dealt.contains(gone)) return;
        if (gone == impostor || dealt.size() - 1 < kind().minPlayers) {
            room.notify(gone == impostor ? gone.name + " to był impostor i wyszedł z gry. Nowe rozdanie." : "Nowe rozdanie, zmienił się skład.");
            deal();
            return;
        }
        int at = dealt.indexOf(gone);
        dealt.remove(gone);
        if (starter == gone) starter = dealt.get(at % dealt.size());
        votes.remove(gone.id);
        votes.values().removeIf(gone.id::equals);
        countIfComplete();
    }

    @Override
    protected void view(Player me, Map<String, Object> v) {
        boolean plays = dealt.contains(me);
        v.put("plays", plays);
        v.put("round", round);
        v.put("starter", starter.id);
        v.put("dealt", dealt.stream().map(p -> p.id).toList());
        v.put("voted", votes.keySet());
        v.put("myVote", votes.get(me.id));
        v.put("lastVote", lastVote);
        v.put("revealed", revealed);
        if (card == null) return;
        String common = swapped ? card.b() : card.a(), odd = swapped ? card.a() : card.b();
        if (plays) v.put("word", me == impostor ? odd : common);
        if (plays && room.impostorKnows) v.put("impostor", me == impostor);
        if (revealed) {
            v.put("impostorName", impostor.name);
            v.put("common", common);
            v.put("odd", odd);
            v.put("caught", caught);
            v.put("survived", round - 1);
        }
    }
}
