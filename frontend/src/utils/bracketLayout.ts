type DrawMatch = { id: string; next_match_id?: string | null }
type Anchor<T> = { match: T; center: number }

/** Centers are measured in first-round row slots, starting at zero. */
export function buildBracketLayout<T extends DrawMatch>(rounds: readonly { round: number; matches: readonly T[] }[]) {
  const rowCount = Math.max(1, rounds[0]?.matches.length || 0)
  let previous: Anchor<T>[] = []
  const columns = rounds.map(({ round, matches }) => {
    const byTarget = new Map<string, Anchor<T>[]>()
    for (const source of previous) {
      const target = source.match.next_match_id
      if (!target) continue
      const feeders = byTarget.get(target) || []
      feeders.push(source)
      byTarget.set(target, feeders)
    }

    const nodes = matches.map((match, index) => {
      const feeders = (byTarget.get(match.id) || []).sort((a, b) => a.center - b.center)
      const first = feeders[0]?.center, last = feeders[feeders.length - 1]?.center
      const center = first === undefined || last === undefined
        ? (index + 0.5) * rowCount / matches.length : (first + last) / 2
      return { match, center, feeders, span: first === undefined || last === undefined ? 0 : last - first }
    })
    previous = nodes
    return { round, nodes }
  })
  return { rowCount, columns }
}
