package org.opensourcepingpong.competition.algorithm;

import java.util.*;

public final class RoundRobinScheduleGenerator {
  private RoundRobinScheduleGenerator() {}

  public record Pair<T>(T a, T b) {}

  public static <T> List<List<Pair<T>>> generate(List<T> source) {
    if (source == null || source.size() < 2
        || source.stream().anyMatch(Objects::isNull)
        || new HashSet<>(source).size() != source.size()) {
      throw new IllegalArgumentException("participants must be at least two unique non-null values");
    }

    List<T> participants = new ArrayList<>(source);
    if (participants.size() % 2 == 1) participants.add(null);
    int size = participants.size();
    List<List<Pair<T>>> rounds = new ArrayList<>();
    for (int roundNumber = 0; roundNumber < size - 1; roundNumber++) {
      List<Pair<T>> round = new ArrayList<>();
      for (int index = 0; index < size / 2; index++) {
        T a = participants.get(index);
        T b = participants.get(size - 1 - index);
        if (a != null && b != null) round.add(new Pair<>(a, b));
      }
      rounds.add(round);
      List<T> next = new ArrayList<>();
      next.add(participants.get(0));
      next.add(participants.get(size - 1));
      next.addAll(participants.subList(1, size - 1));
      participants = next;
    }
    return rounds;
  }
}
