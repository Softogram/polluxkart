import { STATES } from './address'
import type { components } from './api/schema'

type Schemas = components['schemas']

/** What the shop says about delivery to one pincode. */
export type Estimate = Schemas['DeliveryEstimateAnswer']

export type State = NonNullable<Estimate['state']>

/** What admins said about a delivery area. */
export type Rule = Schemas['DeliveryAreaListed']['rule']

/** Six digits, and the first is not 0. The API checks the same (`Pincode` in `api/inventory`). */
export const PINCODE = '[1-9][0-9]{5}'

/** The days that the API takes (`AreaContent.MOST_DAYS` in `api/inventory`). */
export const MOST_DAYS = 30

export const isPincode = (text: string): boolean => new RegExp(`^${PINCODE}$`).test(text)

/** Such as "1 day", "3 days" or "2 to 4 days". */
export function daysOf(fewest: number, most: number): string {
  if (fewest === most) return fewest === 1 ? '1 day' : `${fewest} days`
  return `${fewest} to ${most} days`
}

/**
 * The one sentence that a shopper reads for a pincode. The district and the state stand in it, so that a
 * shopper sees at once when they typed a wrong digit.
 */
export function sentenceOf(estimate: Estimate): string {
  const { outcome, pincode, district, state, fewestDays, mostDays } = estimate
  if (outcome === 'UNKNOWN_PINCODE' || !district || !state) {
    return `We do not know the pincode ${pincode}. Check it, or try another address.`
  }
  const place = `${district}, ${STATES[state]}`
  switch (outcome) {
    case 'IN_DAYS':
      return `Delivery to ${place} in ${daysOf(fewestDays!, mostDays!)}.`
    case 'NOT_DELIVERED':
      return `We do not deliver to ${place} yet. Try another address.`
    case 'NOT_DECIDED':
      return `We cannot say yet how long delivery to ${place} takes.`
  }
}

/** The second sentence, only where admins offer cash on delivery, and so only where the shop delivers. */
export function cashOf(estimate: Estimate): string | null {
  return estimate.outcome === 'IN_DAYS' && estimate.cashOnDelivery
    ? 'Cash on Delivery is available.'
    : null
}

/** What shoppers read there, in a few words for a badge. */
export function shortOf(promise: {
  rule: Rule
  fewestDays?: number | null
  mostDays?: number | null
}): string {
  switch (promise.rule) {
    case 'IN_DAYS':
      return daysOf(promise.fewestDays!, promise.mostDays!)
    case 'NOT_DELIVERED':
      return 'Not delivered'
    case 'NOT_DECIDED':
      return 'Not decided'
  }
}
