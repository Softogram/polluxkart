import type { Route } from 'next'
import { STATES, type Address } from './address'
import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { aboveTheLimit, atTheMostOfOrders, type Cash } from './cash-on-delivery'
import { daysOf } from './delivery'
import { formatPaise } from './format'

export type Quote = components['schemas']['CheckoutQuoteView']
export type QuoteLine = components['schemas']['CheckoutLineView']
export type Delivery = components['schemas']['CheckoutDeliveryView']
export type PaymentMethod = Quote['paymentMethod']
export type Problem = Quote['problems'][number]
export type PlacedOrder = components['schemas']['OrderPlacedView']
export type Coupon = NonNullable<Quote['coupon']>

/*
 * The checkout asks the API for every amount, for the address and the way to pay that the shopper chose. The API
 * works them out from today's prices and the tax engine, and says what stops an order. Nothing here adds anything up.
 */

/**
 * The quote, from the browser, because only a change goes there with the token against other websites. A coupon code
 * goes as the shopper typed it: only the API knows the codes, and whether one takes anything off.
 */
export const askForQuote = (
  addressId: string,
  paymentMethod: PaymentMethod,
  couponCode: string | null = null,
): Promise<Quote> =>
  unwrap(
    browserApi.POST('/api/v1/checkout/quote', {
      body: { addressId, paymentMethod, ...(couponCode === null ? {} : { couponCode }) },
    }),
  )

/**
 * Places the order of the cart, at exactly the total that the page shows, which the API checks against a fresh quote.
 * The same key sends the same attempt again, and gets the same order: after a failure, the page sends it again with
 * the key that it had.
 */
export const placeOrder = (
  key: string,
  { address, pay }: Chosen,
  expectedTotalPaise: number,
  couponCode: string | null = null,
): Promise<PlacedOrder> =>
  unwrap(
    browserApi.POST('/api/v1/orders', {
      params: { header: { 'Idempotency-Key': key } },
      body: {
        addressId: address,
        paymentMethod: pay,
        expectedTotalPaise,
        ...(couponCode === null ? {} : { couponCode }),
      },
    }),
  )

/**
 * What an attempt to place an order is for: the address, the way to pay, the total and the coupon. Another of them is
 * another attempt, with a key of its own.
 */
export const attemptFor = (
  { address, pay }: Chosen,
  totalPaise: number,
  couponCode: string | null = null,
): string => `${address} ${pay} ${totalPaise} ${couponCode ?? ''}`

/**
 * Refusals after which what the page shows is old, so it asks for a fresh quote: a new total, too few left of
 * something, something else that stops the order, a coupon that works no more, or a rule of cash that holds no
 * more.
 */
export const ASKS_FOR_A_FRESH_QUOTE: readonly string[] = [
  'price_changed',
  'not_enough_stock',
  'order_not_ready',
  'coupon_refused',
  'cod_not_available',
]

/**
 * What the API said of the code that the shopper typed, in words. Only the API knows whether a code takes something
 * off, and how much: the discount stands in the quote, and nothing here works it out.
 */
export function couponNote(
  { code, outcome, minimumOrderPaise }: Coupon,
  discountPaise: number,
): string {
  switch (outcome) {
    case 'APPLIES':
      return `${code} takes ${formatPaise(discountPaise)} off your order.`
    case 'NOT_FOUND':
      return `There is no coupon ${code}. Please check the code.`
    case 'PAUSED':
      return `The coupon ${code} cannot be used just now.`
    case 'NOT_STARTED':
      return `The coupon ${code} cannot be used yet.`
    case 'EXPIRED':
      return `The coupon ${code} has ended.`
    case 'USED_UP':
      return `The coupon ${code} has been used as often as it may be.`
    case 'ALREADY_USED':
      return `You have used the coupon ${code} as often as one shopper may.`
    case 'BELOW_MINIMUM':
      return minimumOrderPaise == null
        ? `Your order is too small for the coupon ${code}.`
        : `The coupon ${code} is for goods of ${formatPaise(minimumOrderPaise)} or more.`
  }
}

/** After a changed price, with both totals, once the fresh quote has come. */
export function priceChangedNote(fromPaise: number, toPaise: number): string {
  if (fromPaise === toPaise) {
    return 'The total changed since you looked. Please check your order and place it again.'
  }
  return `The total changed from ${formatPaise(fromPaise)} to ${formatPaise(toPaise)} since you looked. Please check your order and place it again.`
}

/** What happens next with an order that is placed. */
export function placedNote({ paymentMethod, totalPaise }: PlacedOrder): string {
  return paymentMethod === 'CASH_ON_DELIVERY'
    ? `You pay ${formatPaise(totalPaise)} in cash when the parcel comes.`
    : 'Your order waits for its payment.'
}

/** The GST that a total holds: CGST and SGST inside the shop's state, IGST to another. */
export function gstNote({
  supply,
  cgstPaise,
  sgstPaise,
  igstPaise,
}: Pick<Quote, 'supply' | 'cgstPaise' | 'sgstPaise' | 'igstPaise'>): string {
  return supply === 'WITHIN_STATE'
    ? `Inclusive of GST: CGST ${formatPaise(cgstPaise)} and SGST ${formatPaise(sgstPaise)}.`
    : `Inclusive of GST: IGST ${formatPaise(igstPaise)}.`
}

/** What the shopper chose. It stands in the address of the page, so a reload keeps it. */
export interface Chosen {
  address: string
  pay: PaymentMethod
}

/** In the address of the page, `pay=cash` reads better than the API's name. */
const CASH = 'cash'

/**
 * What the address of the page asks for. An address that is not in the book, such as one deleted in another tab,
 * gives way to the first one, which is the default. Null without any address.
 */
export function chosenIn(
  asked: { address?: string | string[]; pay?: string | string[] },
  addresses: Address[],
): Chosen | null {
  const address = addresses.find(({ id }) => id === asked.address) ?? addresses[0]
  if (!address) return null
  return { address: address.id, pay: asked.pay === CASH ? 'CASH_ON_DELIVERY' : 'ONLINE' }
}

/** The address of the checkout with these choices. */
export const checkoutWith = ({ address, pay }: Chosen): Route =>
  `/checkout?address=${address}${pay === 'CASH_ON_DELIVERY' ? `&pay=${CASH}` : ''}` as Route

/** Where a new address is added, which leads back to the checkout with it. */
export const NEW_ADDRESS = '/account/addresses/new?for=checkout' as Route

/** Where an address is corrected, which leads back to the checkout with it. */
export const correctionOf = (address: string): Route =>
  `/account/addresses/${address}?for=checkout` as Route

/** The address form was opened from the checkout: `?for=checkout`. */
export const isForCheckout = (asked: { for?: string | string[] }): boolean =>
  asked.for === 'checkout'

/** What a press on "Save" leads to, from the page that the address form stands on. */
export const afterSaving = (forCheckout: boolean, address: string): Route =>
  forCheckout ? checkoutWith({ address, pay: 'ONLINE' }) : '/account/addresses'

/** The hint of cash says the fee for paying in cash, which the quote tells: see `cashHint`. */
export const PAYMENT_METHODS: Record<PaymentMethod, { name: string; hint: string }> = {
  ONLINE: { name: 'Pay online', hint: 'With UPI, a card or net banking, before we pack it.' },
  CASH_ON_DELIVERY: { name: 'Cash on Delivery', hint: 'Pay the courier when the parcel comes.' },
}

/**
 * When the parcel comes, in the words of the page of a product. Null where it does not come, which a problem of the
 * quote says instead.
 */
export function deliveryNote({
  outcome,
  fewestDays,
  mostDays,
  district,
  state,
}: Delivery): string | null {
  if (outcome !== 'IN_DAYS' || fewestDays == null || mostDays == null || !district || !state)
    return null
  return `Delivery to ${district}, ${STATES[state]} in ${daysOf(fewestDays, mostDays)}.`
}

/**
 * Such as "Free delivery on orders of ₹500 or more.", when the shop delivers free from a value. The quote says so only
 * when delivery costs something below it.
 */
export function freeDeliveryNote({ freeFromPaise }: Delivery): string | null {
  return freeFromPaise == null
    ? null
    : `Free delivery on orders of ${formatPaise(freeFromPaise)} or more.`
}

/** Why a line cannot be ordered as it is, in words that never say how many units there are. Null when it can. */
export function lineNote({ stock, quantity }: QuoteLine): string | null {
  switch (stock) {
    case 'NOT_ON_SALE':
      return 'No longer sold. Please remove it from your cart.'
    case 'OUT_OF_STOCK':
      return 'Out of stock just now. Please remove it from your cart.'
    case 'SHORT_OF_STOCK':
      return `We do not have ${quantity} of this in stock just now. Please choose fewer in your cart.`
    default:
      return null
  }
}

/** What stops the order, in words, and where the shopper can put it right. */
export interface ProblemNote {
  text: string
  fix: { href: Route; text: string } | null
}

/** Every problem of the quote, in its order. An empty cart has a page of its own, so it is not among them. */
export function problemNotes(quote: Quote, address: Address): ProblemNote[] {
  return quote.problems.flatMap((problem) => {
    const note = noteOf(problem, quote.delivery, quote.cash, address)
    return note ? [note] : []
  })
}

function noteOf(
  problem: Problem,
  delivery: Delivery,
  cash: Cash,
  address: Address,
): ProblemNote | null {
  const correct = { href: correctionOf(address.id), text: 'Correct the address' }
  switch (problem) {
    case 'EMPTY_CART':
      return null
    case 'LINES_TO_CHANGE':
      return {
        text: 'Some things in your cart cannot be ordered as they are.',
        fix: { href: '/cart', text: 'Change your cart' },
      }
    case 'UNKNOWN_PINCODE':
      return {
        text: `We do not know the pincode ${address.pincode}. Please check it.`,
        fix: correct,
      }
    case 'STATE_DOES_NOT_FIT':
      return {
        text: `The pincode ${address.pincode} is in ${delivery.state ? STATES[delivery.state] : 'another state'}, but the address says ${STATES[address.state]}.`,
        fix: correct,
      }
    case 'NOT_DELIVERED': {
      const place = delivery.district ?? `the pincode ${address.pincode}`
      return {
        text:
          delivery.outcome === 'NOT_DECIDED'
            ? `We cannot say yet how long delivery to ${place} takes, so we cannot take orders there yet. Please choose another address.`
            : `We do not deliver to ${place} yet. Please choose another address.`,
        fix: null,
      }
    }
    case 'CASH_NOT_OFFERED':
      return {
        text: 'Cash on Delivery is not offered at this address. Please choose to pay online.',
        fix: null,
      }
    case 'CASH_ABOVE_LIMIT':
      return { text: aboveTheLimit(cash, 'Please choose to pay online.'), fix: null }
    case 'CASH_ORDERS_AT_LIMIT':
      return { text: atTheMostOfOrders(cash, 'Please choose to pay online.'), fix: null }
    case 'COUPON_REFUSED':
      return {
        text: 'The coupon does not work on this order. Please remove it, or choose another one.',
        fix: null,
      }
  }
}
