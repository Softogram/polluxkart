const MOMENT = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  day: 'numeric',
  month: 'long',
  year: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
  hour12: true,
})

/**
 * A moment as people in India read it, such as "20 December 2026 at 3:05 pm". Only for the server: a
 * browser may write it a little differently, and React would find two texts for one page.
 */
export function readableMoment(moment: string): string {
  return MOMENT.format(new Date(moment))
}

const DAY = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  day: 'numeric',
  month: 'long',
  year: 'numeric',
})

/** The day in India, such as "20 December 2026". Only for the server, as {@link readableMoment}. */
export function readableDay(moment: string): string {
  return DAY.format(new Date(moment))
}
