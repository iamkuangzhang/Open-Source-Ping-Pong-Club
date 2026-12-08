const BEIJING_OFFSET_MS = 8 * 60 * 60 * 1000

export function isCalendarDate(value: unknown): value is string {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const date = new Date(`${value}T00:00:00Z`)
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value
}

export function isClockTime(value: unknown): value is string {
  return typeof value === 'string' && /^(?:[01]\d|2[0-3]):[0-5]\d$/.test(value)
}

export function toBeijingInstant(date: string, time: string): Date | null {
  if (!isCalendarDate(date) || !isClockTime(time)) return null
  return new Date(`${date}T${time}:00+08:00`)
}

export function beijingDateTime(value: string | number) {
  const time = typeof value === 'number' ? value : Date.parse(value)
  if (!Number.isFinite(time)) return { date: '', time: '' }
  const local = new Date(time + BEIJING_OFFSET_MS).toISOString()
  return { date: local.slice(0, 10), time: local.slice(11, 16) }
}
