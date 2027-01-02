import type { Route } from 'next'
import { readablePhone } from '@/lib/address'
import type { OrderStatus } from '@/lib/orders'
import type { ShownSeller } from '@/lib/seller'
import type { AdminOrder } from '../../words'

/*
 * The packing slip of an order (#454): which one the page prints, and the words of its parts. Nothing here knows a
 * price, because the slip never shows one.
 */

/** The slip of the sale, the slip of its replacement, or none, with why. */
export type Slip = { of: 'sale' | 'replacement' } | { none: string }

/** The statuses of an order whose replacement is due, on its way or delivered (#403, #435). */
const REPLACING: readonly OrderStatus[] = ['REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'REPLACED']

/**
 * Which slip an order has now. An order that waits for its payment, or that was cancelled, has none, so that a packer
 * with an old link in a tab never prints one for an order that must not go out. A replacement is every unit of every
 * line again (#403), so its slip has the sale's lines.
 */
export function slipOf(order: Pick<AdminOrder, 'status'>): Slip {
  if (order.status === 'PENDING_PAYMENT')
    return {
      none: 'This order waits for its payment, so nothing is packed yet. Its packing slip is here once it is paid.',
    }
  if (order.status === 'CANCELLED')
    return { none: 'This order was cancelled, so nothing goes out and it has no packing slip.' }
  return { of: REPLACING.includes(order.status) ? 'replacement' : 'sale' }
}

/** What the packer does with the slip, and with the paper that travels with the goods (Rule 138A(1) of the CGST Rules). */
export function howTo(of: 'sale' | 'replacement'): string[] {
  return [
    'Tick each line as it goes into the box, and put the slip in with it.',
    of === 'sale'
      ? "The invoice is made when you ship the order: print it then from the order's page, and put it with the parcel."
      : "The delivery challan is made when you ship the replacement: print it then from the order's page, and put it with the parcel.",
  ]
}

/** A line as it stands on the shelf, such as "Galaxy A56, Black", or its name alone when it has no choices. */
export const lineName = (line: Pick<AdminOrder['lines'][number], 'name' | 'choices'>): string =>
  line.choices ? `${line.name}, ${line.choices}` : line.name

/** Whom to tell when something is missing, once admins typed in who sells (#171). */
export const missingLine = (care: ShownSeller['customerCare']): string =>
  `Something missing? Write to ${care.email} or call ${readablePhone(care.phone)}, with the order number.`

/** The packing slip of one order. */
export const slipPage = (number: string): Route =>
  `/admin/orders/${encodeURIComponent(number)}/packing-slip` as Route
