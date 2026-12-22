import type { Route } from 'next'
import type { components } from './api/schema'

/** One order of the shopper, as it was placed, and where it stands (#135). */
export type ShownOrder = components['schemas']['OrderShownView']
export type OrderLine = ShownOrder['lines'][number]

/** The page after "Place order", which the email of the order leads to too. */
export const confirmationOf = (number: string): Route =>
  `/orders/${encodeURIComponent(number)}/confirmation` as Route

const DAY = new Intl.DateTimeFormat('en-IN', {
  day: 'numeric',
  month: 'long',
  year: 'numeric',
  timeZone: 'Asia/Kolkata',
})

/** Such as "22 December 2026", the day in India, wherever the page is made. */
export const dayOf = (instant: string): string => DAY.format(new Date(instant))

/** What the page says first: where the order stands, and never thanks for an order that is cancelled. */
export function headingOf({ status }: Pick<ShownOrder, 'status'>): string {
  switch (status) {
    case 'PENDING_PAYMENT':
      return 'Your order waits for its payment'
    case 'CANCELLED':
      return 'This order is cancelled'
    default:
      return 'Thank you, your order is placed'
  }
}
