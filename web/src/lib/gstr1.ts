import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'

/** What an admin asks for: a month such as "2026-12", alone or with the whole quarter around it (#158). */
type Asked = components['schemas']['Gstr1Asked']

export interface Period extends Asked {
  /** Such as "December 2026" or "Oct to Dec 2026", which is short enough for the narrowest phone. */
  text: string
  /** Not over yet in India, so more invoices and credit notes can follow. */
  isRunning: boolean
}

const MONTHS = [
  'January',
  'February',
  'March',
  'April',
  'May',
  'June',
  'July',
  'August',
  'September',
  'October',
  'November',
  'December',
]

/**
 * The months and the quarters of this financial year and of the one before that have begun, the newest first. A
 * financial year is from April to March.
 *
 * @param today in India, such as "2026-12-28"
 */
export function periodsUntil(today: string): { months: Period[]; quarters: Period[] } {
  const [year = 0, month = 0] = today.split('-').map(Number)
  const now = inMonths(year, month)
  const first = inMonths(month >= 4 ? year - 1 : year - 2, 4)
  const months: Period[] = []
  const quarters: Period[] = []
  for (let one = now; one >= first; one--) {
    months.push({
      month: named(one),
      span: 'MONTH',
      text: `${nameOf(one)} ${yearOf(one)}`,
      isRunning: one === now,
    })
    // The first month of a quarter stands for it.
    if (one % 3 === 0) {
      quarters.push({
        month: named(one),
        span: 'QUARTER',
        text: `${shortNameOf(one)} to ${shortNameOf(one + 2)} ${yearOf(one)}`,
        isRunning: one + 2 >= now,
      })
    }
  }
  return { months, quarters }
}

/** Months since the year 0, so that one can count over the end of a year. January is a multiple of 12. */
const inMonths = (year: number, month: number) => year * 12 + month - 1
const yearOf = (months: number) => Math.floor(months / 12)
const nameOf = (months: number) => MONTHS[months % 12]!
const shortNameOf = (months: number) => nameOf(months).slice(0, 3)
const named = (months: number) => `${yearOf(months)}-${String((months % 12) + 1).padStart(2, '0')}`

/** The ZIP with the numbers of this period. It is a POST, because the shop writes down who took one. */
export const gstr1Of = ({ month, span }: Asked): Promise<Blob> =>
  unwrap(
    browserApi.POST('/api/v1/admin/invoices/gstr-1', {
      body: { month, span },
      parseAs: 'blob',
    }),
  )

/** As the API names the file too. */
export function fileNameOfGstr1({ month, span }: Asked): string {
  if (span === 'MONTH') return `gstr-1-${month}.zip`
  const [year = 0, inYear = 0] = month.split('-').map(Number)
  const first = inMonths(year, inYear) - ((inYear - 1) % 3)
  return `gstr-1-${named(first)}-to-${named(first + 2)}.zip`
}
