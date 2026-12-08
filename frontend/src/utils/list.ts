/** 追加分页结果时按 id 去重，避免重复触发「加载更多」把同一页追加两次。 */
export function appendById<T extends { id: string }>(existing: T[], incoming: T[]): T[] {
  const seen = new Set(existing.map(item => item.id))
  return [...existing, ...incoming.filter(item => !seen.has(item.id))]
}
