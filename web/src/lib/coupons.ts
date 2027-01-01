import type { components } from './api/schema'
import { formatPaise } from './format'

/**
 * A coupon as admins keep it (#162). Shoppers type its code at checkout, and only the API checks it and works out its
 * discount, from the cart of the moment. This only puts its terms into words.
 */
export type Coupon = components['schemas']['CouponAdminView']

/** What a change sends: everything but the code, which never changes, and the status, which has a press of its own. */
export type Terms = components['schemas']['CouponAdminTerms']

export type Kind = Terms['kind']
export type Standing = Coupon['standing']

/** Where a coupon stands today, in words, with the look of its badge. */
export const STANDINGS: Record<Standing, { text: string; kind: 'success' | 'outline' }> = {
  RUNNING: { text: 'Running', kind: 'success' },
  PAUSED: { text: 'Paused', kind: 'outline' },
  NOT_STARTED: { text: 'Not started yet', kind: 'outline' },
  ENDED: { text: 'Ended', kind: 'outline' },
  USED_UP: { text: 'Used up', kind: 'outline' },
}

export const KINDS: Record<Kind, { name: string; hint: string }> = {
  PERCENT: {
    name: 'A share of the goods',
    hint: 'Such as 10% off, with a most that it takes off.',
  },
  FIXED: { name: 'An amount off the goods', hint: 'Such as ₹500 off.' },
}

/** Such as "10% off the goods, at most ₹500, for goods of ₹2,000 or more." The fee for delivery is never in it. */
export function termsInWords({
  kind,
  percent,
  amountPaise,
  minimumOrderPaise,
  maximumDiscountPaise,
}: Terms): string {
  const off =
    kind === 'PERCENT'
      ? `${percent ?? 0}% off the goods${maximumDiscountPaise == null ? '' : `, at most ${formatPaise(maximumDiscountPaise)}`}`
      : `${formatPaise(amountPaise ?? 0)} off the goods`
  return minimumOrderPaise == null
    ? `${off}.`
    : `${off}, for goods of ${formatPaise(minimumOrderPaise)} or more.`
}

/** Such as "3 of 100 orders used it" or "3 orders used it, with no limit". */
export function usesInWords({ uses, totalLimit }: Pick<Coupon, 'uses' | 'totalLimit'>): string {
  const used = `${uses.toLocaleString('en-IN')} ${uses === 1 ? 'order' : 'orders'}`
  return totalLimit == null
    ? `${used} used it, with no limit`
    : `${uses.toLocaleString('en-IN')} of ${totalLimit.toLocaleString('en-IN')} orders used it`
}

/** Such as "From 1 December 2026 to 31 December 2026" or "From 1 December 2026, with no end". */
export function daysInWords({ startsOn, endsOn }: Pick<Terms, 'startsOn' | 'endsOn'>): string {
  return endsOn == null
    ? `From ${dayInWords(startsOn)}, with no end`
    : `From ${dayInWords(startsOn)} to ${dayInWords(endsOn)}`
}

/** A day of the API, 2026-12-31, as people in India read it: 31 December 2026. */
export function dayInWords(day: string): string {
  const match = /^([0-9]{4})-([0-9]{2})-([0-9]{2})$/.exec(day)
  if (!match) return day
  const [, year, month, date] = match
  return new Date(Date.UTC(Number(year), Number(month) - 1, Number(date))).toLocaleDateString(
    'en-IN',
    { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' },
  )
}

/** Today in India, as the API writes a day. The shop's days begin at midnight in India, wherever the server runs. */
export const todayInIndia = (now: Date = new Date()): string =>
  new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(now)

/** From this share, a coupon takes off at least half of every order that uses it. */
const LARGE_PERCENT = 50
/** From this amount, ₹5,000, one order costs the shop a lot. */
const LARGE_AMOUNT_PAISE = 500_000

/**
 * Whether the coupon takes off so much that the form asks first: half the goods or more, or ₹5,000 or more. A wrong
 * digit there costs the shop money on every order until somebody notices.
 */
export const isLarge = ({ kind, percent, amountPaise }: Terms): boolean =>
  kind === 'PERCENT' ? (percent ?? 0) >= LARGE_PERCENT : (amountPaise ?? 0) >= LARGE_AMOUNT_PAISE

/** For the column "Used": how many orders used it, such as "38", and of how many, "of 500" or "no limit". */
export const usedOf = ({ uses, totalLimit }: Pick<Coupon, 'uses' | 'totalLimit'>) => ({
  count: uses.toLocaleString('en-IN'),
  of: totalLimit == null ? 'no limit' : `of ${totalLimit.toLocaleString('en-IN')}`,
})

/** Under "Used so far" on a coupon's page: "of 500 orders", or "orders, with no limit". */
export const usedOfOrders = ({ totalLimit }: Pick<Coupon, 'totalLimit'>): string =>
  totalLimit == null
    ? 'orders, with no limit'
    : `of ${totalLimit.toLocaleString('en-IN')} ${totalLimit === 1 ? 'order' : 'orders'}`

/** Whether checkout takes the coupon today: it runs. Every other standing keeps it out of checkout. */
export const isTakenToday = ({ standing }: Pick<Coupon, 'standing'>): boolean =>
  standing === 'RUNNING'

/** Under "Checkout takes these today": "One is running.", "3 are running." or that none is. */
export function runningInWords(count: number): string {
  if (count === 0) return 'None is running, so checkout takes no code today.'
  return count === 1 ? 'One is running.' : `${count.toLocaleString('en-IN')} are running.`
}
