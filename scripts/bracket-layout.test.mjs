import assert from 'node:assert/strict'
import test from 'node:test'
import { buildBracketLayout } from '../frontend/src/utils/bracketLayout.ts'

function knockout(players) {
  const size = 2 ** Math.ceil(Math.log2(players))
  return Array.from({ length: Math.log2(size) }, (_, column) => ({
    round: column + 1,
    matches: Array.from({ length: size / 2 ** (column + 1) }, (_, index) => ({
      id: `${column + 1}-${index + 1}`,
      next_match_id: index < 1 && size / 2 ** (column + 1) === 1 ? null : `${column + 2}-${Math.floor(index / 2) + 1}`,
      bye: column === 0 && index < size - players,
    })),
  }))
}

test('full knockout brackets keep the last card in bounds and center every later match between its feeders', () => {
  for (const players of [2, 4, 8, 13, 16, 33, 64]) {
    const rounds = knockout(players)
    const { rowCount, columns } = buildBracketLayout(rounds)
    const first = columns[0].nodes
    assert.equal(rowCount, rounds[0].matches.length)
    assert.equal(first.at(-1).center, rowCount - 0.5)
    assert.equal(first.filter(node => node.match.bye).length, rowCount * 2 - players)
    for (const column of columns.slice(1)) {
      for (const node of column.nodes) {
        assert.equal(node.feeders.length, 2)
        assert.ok(node.feeders.every(source => source.match.next_match_id === node.match.id))
        assert.equal(node.center, (node.feeders[0].center + node.feeders[1].center) / 2)
      }
    }
  }
})

test('the fourth match of round two takes first-round matches seven and eight, never six', () => {
  const { columns } = buildBracketLayout(knockout(16))
  const matchFour = columns[1].nodes[3]
  assert.deepEqual(matchFour.feeders.map(node => node.match.id), ['1-7', '1-8'])
  assert.equal(matchFour.center, 7)
})

test('uses explicit next-match links and draws no invented feeder for a missing link', () => {
  const rounds = knockout(8)
  const first = rounds[0].matches
  first[1].next_match_id = '2-2'
  first[2].next_match_id = '2-1'
  first[3].next_match_id = null
  const [one, two] = buildBracketLayout(rounds).columns[1].nodes
  assert.deepEqual(one.feeders.map(source => source.match.id), ['1-1', '1-3'])
  assert.equal(one.center, 1.5)
  assert.deepEqual(two.feeders.map(source => source.match.id), ['1-2'])
  assert.equal(two.center, 1.5)
  assert.equal(two.span, 0)
})
