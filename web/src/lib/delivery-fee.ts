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
