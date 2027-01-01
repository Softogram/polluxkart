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

const TIME = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  hour: 'numeric',
  minute: '2-digit',
  hour12: true,
})

/** The time of day in India, such as "3:05 pm", beside the day that it belongs to. Only for the server. */
export function readableTime(moment: string): string {
  return TIME.format(new Date(moment))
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

/** A day as the API names it, such as "2027-01-09", as people in India read it: "9 January 2027". */
export function readableDate(day: string): string {
  return DAY.format(new Date(`${day}T12:00:00+05:30`))
}

const PARTS_OF_A_DAY = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Kolkata',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})

/** The day in India as a file name has it, such as "2026-12-20", which sorts as days do. */
export function fileDayInIndia(moment: string): string {
  const parts = Object.fromEntries(
    PARTS_OF_A_DAY.formatToParts(new Date(moment)).map((part) => [part.type, part.value]),
  )
  return `${parts.year}-${parts.month}-${parts.day}`
}
