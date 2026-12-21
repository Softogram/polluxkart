import { STATES } from './address'
import type { components } from './api/schema'

type Schemas = components['schemas']

/** What the shop says about delivery to one pincode. */
export type Estimate = Schemas['DeliveryEstimateAnswer']

/** What admins said about one state or union territory, with the version that a change sends back. */
export type Zone = Schemas['DeliveryZoneView']

export type State = Zone['state']
export type Rule = Zone['rule']

/** Six digits, and the first is not 0. The API checks the same (`Pincode` in `api/inventory`). */
export const PINCODE = '[1-9][0-9]{5}'

/** The days that the API takes (`DeliveryZone.MOST_DAYS` in `api/inventory`). */
export const MOST_DAYS = 30

export const isPincode = (text: string): boolean => new RegExp(`^${PINCODE}$`).test(text)

/** Such as "1 day", "3 days" or "2 to 4 days". */
export function daysOf(fewest: number, most: number): string {
  if (fewest === most) return fewest === 1 ? '1 day' : `${fewest} days`
  return `${fewest} to ${most} days`
}

/**
 * The one sentence that a shopper reads for a pincode. The district and the state stand in it, so that a
 * shopper sees at once when they typed a wrong digit. It never says anything about cash on delivery.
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

/** The part of the address of a zone's page, such as "uttar-pradesh". */
export const slugOf = (state: State): string => state.toLowerCase().replaceAll('_', '-')

/** The state of such a part, or null for one that is no state. */
export function stateOf(slug: string): State | null {
  const state = slug.toUpperCase().replaceAll('-', '_')
  return Object.hasOwn(STATES, state) && slugOf(state as State) === slug ? (state as State) : null
}

/** In the order of their names, as people look for them. */
export const byName = (zones: readonly Zone[]): Zone[] =>
  zones.toSorted((one, other) => STATES[one.state].localeCompare(STATES[other.state], 'en-IN'))

/** What shoppers read there, in a few words for a badge. */
export function shortOf(zone: Pick<Zone, 'rule' | 'fewestDays' | 'mostDays'>): string {
  switch (zone.rule) {
    case 'IN_DAYS':
      return daysOf(zone.fewestDays!, zone.mostDays!)
    case 'NOT_DELIVERED':
      return 'Not delivered'
    case 'NOT_DECIDED':
      return 'Not decided'
  }
}

/** What shoppers there read after a save, for the admin who saved it. */
export function savedOf(zone: Pick<Zone, 'state' | 'rule' | 'fewestDays' | 'mostDays'>): string {
  const where = `Saved. Shoppers in ${STATES[zone.state]} now read`
  switch (zone.rule) {
    case 'IN_DAYS':
      return `${where} that delivery takes ${daysOf(zone.fewestDays!, zone.mostDays!)}.`
    case 'NOT_DELIVERED':
      return `${where} that we do not deliver there yet.`
    case 'NOT_DECIDED':
      return `${where} that we cannot say yet how long delivery takes.`
  }
}

/** Such as "Shoppers in 3 states read how many days delivery takes. 1 state is not delivered to." */
export function summaryOf(zones: readonly Zone[]): string {
  const count = (rule: Rule) => zones.filter((zone) => zone.rule === rule).length
  const [inDays, notDelivered, notDecided] = [
    count('IN_DAYS'),
    count('NOT_DELIVERED'),
    count('NOT_DECIDED'),
  ]
  const states = (number: number) => (number === 1 ? '1 state' : `${number} states`)
  const is = (number: number) => (number === 1 ? 'is' : 'are')
  return [
    inDays === 0
      ? 'No shopper reads yet how many days delivery takes.'
      : `Shoppers in ${states(inDays)} read how many days delivery takes.`,
    notDelivered > 0 && `${states(notDelivered)} ${is(notDelivered)} not delivered to.`,
    notDecided > 0 &&
      `${states(notDecided)} ${is(notDecided)} not decided yet, and ${notDecided === 1 ? 'its' : 'their'} shoppers read that we cannot say yet.`,
  ]
    .filter(Boolean)
    .join(' ')
}
