import type { components } from './api/schema'
import { formatPaise } from './format'

/**
 * The rule of cash on delivery for the whole shop, as admins set it (#134): the highest total that one order may cost
 * in cash, how many orders in cash one shopper may have on their way at once, and a fee for paying in cash. Only the
 * API applies it, in the checkout quote and when an order is placed. This only puts it into words.
 */
export type CashRule = components['schemas']['CashOnDeliveryView']

/** What a change sends. */
export type CashRuleForm = components['schemas']['CashOnDeliveryForm']

/** What the checkout quote tells about cash for one order. */
export type Cash = components['schemas']['CheckoutCashView']

/** Such as "1 order" or "2 orders". */
export const ordersOf = (count: number): string => (count === 1 ? '1 order' : `${count} orders`)

/**
 * Such as "Orders of up to ₹50,000 may be paid in cash. A shopper may have 2 orders on their way at once that they pay
 * in cash. Paying in cash costs nothing more."
 */
export function ruleInWords({ mostTotalPaise, openOrdersMost, feePaise }: CashRuleForm): string {
  const atOnce =
    openOrdersMost === 1
      ? 'A shopper may have 1 order on its way at a time that they pay in cash.'
      : `A shopper may have ${openOrdersMost} orders on their way at once that they pay in cash.`
  const fee =
    feePaise === 0
      ? 'Paying in cash costs nothing more.'
      : `Paying in cash adds ${formatPaise(feePaise)} to an order.`
  return `Orders of up to ${formatPaise(mostTotalPaise)} may be paid in cash. ${atOnce} ${fee}`
}

/** Whether two rules are the same, so that a save of the same needs no question. */
export const isSameRule = (one: CashRuleForm, other: CashRuleForm): boolean =>
  one.mostTotalPaise === other.mostTotalPaise &&
  one.openOrdersMost === other.openOrdersMost &&
  one.feePaise === other.feePaise

/** "Pay the courier when the parcel comes.", with the fee when there is one. */
export function cashHint(feePaise: number): string {
  const hint = 'Pay the courier when the parcel comes.'
  return feePaise === 0 ? hint : `${hint} ${formatPaise(feePaise)} more for paying in cash.`
}

/** Why the highest total stops cash for this order, ending with what the shopper can do. */
export const aboveTheLimit = (
  { mostTotalPaise }: Pick<Cash, 'mostTotalPaise'>,
  then: string,
): string => `Cash on Delivery is for orders up to ${formatPaise(mostTotalPaise)}. ${then}`

/**
 * Why the shopper's open cash orders stop cash for this order, ending with what the shopper can do. A shopper can be
 * above the most after an admin lowered it, so the sentence names both numbers then.
 */
export function atTheMostOfOrders({ openOrders, openOrdersMost }: Cash, then: string): string {
  const onTheirWay = `You have ${ordersOf(openOrders)} on ${openOrders === 1 ? 'its' : 'their'} way that you pay in cash`
  return openOrders > openOrdersMost
    ? `${onTheirWay}, and the most at once is ${openOrdersMost}. ${then}`
    : `${onTheirWay}, which is the most at once. ${then}`
}

/**
 * Where the area offers cash but a limit stops this order, the sentences that stand in place of the choice while the
 * shopper pays online. None where cash may be chosen, or where the area does not offer it at all.
 */
export function cashRefusedNotes(cash: Cash): string[] {
  return cash.refusals.flatMap((refusal) => {
    switch (refusal) {
      case 'CASH_ABOVE_LIMIT':
        return [aboveTheLimit(cash, 'Please pay online.')]
      case 'CASH_ORDERS_AT_LIMIT':
        return [atTheMostOfOrders(cash, 'Please pay online, or order again once one has come.')]
      default:
        return []
    }
  })
}

/** The area of the address offers cash, whatever the limits say. */
export const isOfferedHere = (cash: Cash): boolean => !cash.refusals.includes('CASH_NOT_OFFERED')

/** The rule's three numbers for the tiles of "The rule now". */
export const tilesOf = ({ mostTotalPaise, openOrdersMost, feePaise }: CashRuleForm) =>
  [
    { label: 'One order, at most', value: formatPaise(mostTotalPaise), kind: 'most' },
    { label: 'On their way at once', value: ordersOf(openOrdersMost), kind: 'atOnce' },
    {
      label: 'Fee for paying in cash',
      value: feePaise === 0 ? 'None' : formatPaise(feePaise),
      kind: 'fee',
    },
  ] as const

/** How many areas offer cash, for the way to the areas: "3 of your areas offer it.", or that none does. */
export function areasWithCash(offering: number): string {
  if (offering === 0) return 'None of your areas offers it yet.'
  return offering === 1 ? '1 of your areas offers it.' : `${offering} of your areas offer it.`
}
