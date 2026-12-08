package org.opensourcepingpong.competition.algorithm;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class GroupRankingTest {
    private final UUID a=new UUID(0,1),b=new UUID(0,2),c=new UUID(0,3),d=new UUID(0,4);

    @Test void totalWinsThenHeadToHead() {
        var rows = GroupRanking.rank(List.of(d,c,b,a), List.of(
            win(a,b,2,0,22,0), win(a,c,2,0,22,0), win(d,a,2,0,22,0),
            win(b,c,2,0,22,0), win(b,d,2,0,22,0), win(c,d,2,0,22,0)), Map.of());
        assertEquals(List.of(a,b,c,d), rows.stream().map(GroupRanking.Row::userId).toList());
        assertEquals(List.of(2,2,1,1), rows.stream().map(GroupRanking.Row::wins).toList());
        assertEquals(List.of(1,2,3,4), rows.stream().map(GroupRanking.Row::rank).toList());
    }

    @Test void comparesGameRateBeforePointRatio() {
        var rows = GroupRanking.rank(List.of(b,c,a), List.of(
            win(a,b,2,0,22,20), win(b,c,2,1,22,23), win(c,a,2,1,22,28)), Map.of());
        assertEquals(List.of(a,c,b), rows.stream().map(GroupRanking.Row::userId).toList());
    }

    @Test void equalGameRatesUsePointRatio() {
        var rows = GroupRanking.rank(List.of(c,b,a), List.of(
            win(a,b,2,0,22,10), win(b,c,2,0,22,16), win(c,a,2,0,22,21)), Map.of());
        assertEquals(List.of(a,c,b), rows.stream().map(GroupRanking.Row::userId).toList());
    }

    @Test void unresolvedPlayersShareRankAndOnlyValidatedDecisionsBreakTie() {
        var fixtures = List.of(win(a,b,2,0,22,18), win(b,c,2,0,22,18), win(c,a,2,0,22,18));
        var unresolved = GroupRanking.rank(List.of(a,b,c), fixtures, Map.of());
        assertTrue(unresolved.stream().allMatch(row -> row.rank()==1 && row.tieStatus().equals("TIE_UNRESOLVED")));
        assertEquals(unresolved, GroupRanking.rank(List.of(c,b,a), fixtures, Map.of(a, 2)));
        var decided = GroupRanking.rank(List.of(a,b,c), fixtures, Map.of(a,3,b,1,c,2));
        assertEquals(List.of(b,c,a), decided.stream().map(GroupRanking.Row::userId).toList());
        assertTrue(decided.stream().allMatch(row -> row.tieStatus().equals("MANUAL")));
    }

    private GroupRanking.Match win(UUID winner, UUID loser, int games, int lost, int points, int against) {
        return new GroupRanking.Match(winner, loser, winner, games, lost, points, against);
    }
}
