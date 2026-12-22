const koreanTimeFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

export function getKoreanTime(now = new Date()) {
  const parts = Object.fromEntries(koreanTimeFormatter.formatToParts(now).map(({ type, value }) => [type, value]))
  return {
    date: `${parts.year}-${parts.month}-${parts.day}`,
    minuteOfDay: Number(parts.hour) * 60 + Number(parts.minute),
  }
}

export type HarborTimeOfDay = 'day' | 'sunset' | 'night'

export function getHarborTimeOfDay(now = new Date()): HarborTimeOfDay {
  const { minuteOfDay } = getKoreanTime(now)
  if (minuteOfDay < 390 || minuteOfDay >= 1140) return 'night'
  return minuteOfDay < 1020 ? 'day' : 'sunset'
}
