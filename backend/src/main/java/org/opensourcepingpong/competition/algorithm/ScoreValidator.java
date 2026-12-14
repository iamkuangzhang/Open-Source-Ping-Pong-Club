package org.opensourcepingpong.competition.algorithm;

import java.util.List;

public final class ScoreValidator {
  private ScoreValidator() {}

  public record Game(int a, int b) {}

  public static int winner(Game game) {
    int leading = Math.max(game.a, game.b), trailing = Math.min(game.a, game.b);
    // A game ends on the first winning point, not on any later two-point lead.
    if (trailing < 0 || (trailing < 10 ? leading != 11 : leading - trailing != 2)) {
      throw new IllegalArgumentException("MATCH_INVALID_SCORE");
    }
    return game.a > game.b ? 0 : 1;
  }

  public static int matchWinner(int bestOf, List<Game> games) {
    if (bestOf != 3 && bestOf != 5 && bestOf != 7) throw new IllegalArgumentException();
    int needed = bestOf / 2 + 1;
    int a = 0;
    int b = 0;
    for (Game game : games) {
      if (a == needed || b == needed) throw new IllegalArgumentException("extra game");
      if (winner(game) == 0) a++;
      else b++;
    }
    if (a != needed && b != needed) throw new IllegalArgumentException("incomplete");
    return a > b ? 0 : 1;
  }

  public record Result(int a, int b) {
    public int winningSlot() { return a > b ? 0 : 1; }
  }

  /** A complete aggregate is enough; if game scores are supplied they must describe that exact result. */
  public static Result result(int bestOf, Integer aGames, Integer bGames, List<Game> games) {
    if (bestOf != 3 && bestOf != 5 && bestOf != 7) throw new IllegalArgumentException();
    if ((aGames == null) != (bGames == null)) throw new IllegalArgumentException();
    if (!games.isEmpty()) {
      matchWinner(bestOf, games);
      int a = (int) games.stream().filter(game -> winner(game) == 0).count();
      int b = games.size() - a;
      if (aGames != null && (aGames != a || bGames != b)) throw new IllegalArgumentException();
      return new Result(a, b);
    }
    int needed = bestOf / 2 + 1;
    if (aGames == null || Math.min(aGames, bGames) < 0 || Math.min(aGames, bGames) >= needed
        || Math.max(aGames, bGames) != needed) throw new IllegalArgumentException();
    return new Result(aGames, bGames);
  }
}
