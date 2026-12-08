package org.opensourcepingpong.competition.algorithm;

import java.math.BigInteger;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class GroupRanking {
    private GroupRanking() {}

    public record Match(UUID a, UUID b, UUID winner, long gamesA, long gamesB, long pointsA, long pointsB) {}
    public record Row(UUID userId, int rank, int wins, int losses, String tieStatus) {}

    public static List<Row> rank(Collection<UUID> participants, List<Match> results, Map<UUID, Integer> decisions) {
        Map<UUID, Stats> overall = stats(new HashSet<>(participants), results);
        var byWins = new TreeMap<Integer, List<UUID>>(Comparator.reverseOrder());
        for (UUID id : participants) byWins.computeIfAbsent(overall.get(id).wins, __ -> new ArrayList<>()).add(id);
        List<Row> output = new ArrayList<>();
        for (var tied : byWins.values()) {
            var mini = stats(new HashSet<>(tied), results);
            Comparator<UUID> byMini = (a, b) -> compare(mini.get(b), mini.get(a));
            tied.sort(byMini.thenComparing(Function.identity()));
            for (int first = 0; first < tied.size();) {
                int end = first + 1;
                while (end < tied.size() && byMini.compare(tied.get(first), tied.get(end)) == 0) end++;
                var cohort = new ArrayList<>(tied.subList(first, end));
                int rank = output.size() + 1;
                var ranks = cohort.stream().map(decisions::get).filter(Objects::nonNull).collect(Collectors.toSet());
                boolean manuallyResolved = cohort.size() > 1 && ranks.size() == cohort.size()
                    && ranks.stream().allMatch(r -> r >= rank && r < rank + cohort.size());
                if (manuallyResolved) cohort.sort(Comparator.comparingInt(decisions::get));
                for (int i = 0; i < cohort.size(); i++) {
                    UUID id = cohort.get(i);
                    Stats s = overall.get(id);
                    output.add(new Row(id, manuallyResolved ? rank+i : rank, s.wins, s.losses,
                        cohort.size() == 1 ? "NONE" : manuallyResolved ? "MANUAL" : "TIE_UNRESOLVED"));
                }
                first = end;
            }
        }
        return output;
    }

    private static Map<UUID, Stats> stats(Set<UUID> players, List<Match> results) {
        Map<UUID, Stats> stats = new HashMap<>();
        players.forEach(id -> stats.put(id, new Stats()));
        for (Match m : results) {
            if (!players.contains(m.a()) || !players.contains(m.b())) continue;
            stats.get(m.a()).add(m.a().equals(m.winner()), m.gamesA(), m.gamesB(), m.pointsA(), m.pointsB());
            stats.get(m.b()).add(m.b().equals(m.winner()), m.gamesB(), m.gamesA(), m.pointsB(), m.pointsA());
        }
        return stats;
    }

    private static int compare(Stats a, Stats b) {
        int wins = Integer.compare(a.wins, b.wins);
        if (wins != 0) return wins;
        int games = ratio(a.gamesWon, a.gamesWon+a.gamesLost, b.gamesWon, b.gamesWon+b.gamesLost);
        return games != 0 ? games : ratio(a.pointsWon, a.pointsLost, b.pointsWon, b.pointsLost);
    }

    private static int ratio(long a, long aDen, long b, long bDen) {
        if (a == 0 && aDen == 0) aDen = 1;
        if (b == 0 && bDen == 0) bDen = 1;
        return BigInteger.valueOf(a).multiply(BigInteger.valueOf(bDen))
            .compareTo(BigInteger.valueOf(b).multiply(BigInteger.valueOf(aDen)));
    }

    private static final class Stats {
        int wins, losses;
        long gamesWon, gamesLost, pointsWon, pointsLost;
        void add(boolean won, long gamesFor, long gamesAgainst, long pointsFor, long pointsAgainst) {
            if (won) wins++; else losses++;
            gamesWon += gamesFor;
            gamesLost += gamesAgainst;
            pointsWon += pointsFor;
            pointsLost += pointsAgainst;
        }
    }
}
