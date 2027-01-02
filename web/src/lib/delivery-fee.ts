import type { components } from './api/schema'
import { formatPaise } from './format'

/**
 * The rule of the delivery fee for the whole shop, as admins set it (#132). Only the API works out a fee, in the
 * checkout quote. This only puts the rule into words.
 */
export type DeliveryFee = components['schemas']['DeliveryFeeView']

/** What a change sends: the fee, and the value from which delivery is free, or null for none. */
export type FeeRule = components['schemas']['DeliveryFeeForm']

/** Such as "Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free." */
export function ruleInWords({ feePaise, freeFromPaise }: FeeRule): string {
  if (feePaise === 0) return 'Delivery is free for every order.'
  const fee = formatPaise(feePaise)
  if (freeFromPaise == null) return `Every order pays ${fee} for delivery.`
  const from = formatPaise(freeFromPaise)
  return `Orders below ${from} pay ${fee} for delivery. Orders of ${from} or more are delivered free.`
}

/** Whether two rules charge the same. "Free from" is the same whether it is null or missing. */
export const isSameRule = (one: FeeRule, other: FeeRule): boolean =>
  one.feePaise === other.feePaise && (one.freeFromPaise ?? null) === (other.freeFromPaise ?? null)

/** The rule's numbers for the tiles of "The rule now": what an order pays, and from which value it is free. */
export function tilesOf({ feePaise, freeFromPaise }: FeeRule): {
  label: string
  value: string
  isFree: boolean
}[] {
  if (feePaise === 0) return [{ label: 'Every order', value: 'Free', isFree: true }]
  const fee = formatPaise(feePaise)
  if (freeFromPaise == null) return [{ label: 'Every order', value: fee, isFree: false }]
  const from = formatPaise(freeFromPaise)
  return [
    { label: `Below ${from}`, value: fee, isFree: false },
    { label: `${from} or more`, value: 'Free', isFree: true },
  ]
}

/** The sentence under the delivery at checkout, such as "Free delivery on orders of ₹499 or more.", or null. */
export const freeFromNote = (freeFromPaise: number | null | undefined): string | null =>
  freeFromPaise == null ? null : `Free delivery on orders of ${formatPaise(freeFromPaise)} or more.`

/**
 * The delivery line of the checkout as shoppers read it under each part of the rule: the fee, or "Free", and its
 * sentence. Only the rule's own amounts stand in it, because the website works out no sum (#428).
 */
export function checkoutLinesOf({ feePaise, freeFromPaise }: FeeRule): {
  when: string
  delivery: string
  note: string | null
}[] {
  if (feePaise === 0) return [{ when: 'Every order', delivery: 'Free', note: null }]
  const fee = formatPaise(feePaise)
  if (freeFromPaise == null) return [{ when: 'Every order', delivery: fee, note: null }]
  const from = formatPaise(freeFromPaise)
  return [
    { when: `Goods below ${from}`, delivery: fee, note: freeFromNote(freeFromPaise) },
    { when: `Goods of ${from} or more`, delivery: 'Free', note: freeFromNote(freeFromPaise) },
  ]
}
