import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { MOST_LINES } from './cart'
import { askForCart } from './known-cart'

/** What "Buy again" did with each line of a past order (#356). It holds no price: the cart shows today's. */
export type BoughtAgain = components['schemas']['OrderBoughtAgainView']
export type BoughtLine = BoughtAgain['lines'][number]

/**
 * Puts the lines of the shopper's own order that are still on sale into their cart. It sends no body: the API reads
 * the order's own lines. Then it reads the cart, so the count in the header and the drawer show it at once; when that
 * read fails, the answer stands all the same, and the count follows on the next page.
 */
export async function buyAgain(number: string): Promise<BoughtAgain> {
  const bought = await unwrap(
    browserApi.POST('/api/v1/orders/{number}/buy-again', { params: { path: { number } } }),
  )
  try {
    await askForCart()
  } catch {
    // The cart is as the answer says; only the count is behind.
  }
  return bought
}

/** The first sentence after a press: how many lines of the order are in the cart, from the API's own counts. */
export function summaryOf({ lines, inCart, leftOut }: BoughtAgain): string {
  if (leftOut === 0) return "Everything from this order is in your cart, at today's prices."
  if (inCart === 0) return 'Nothing from this order could go into your cart.'
  const are = inCart === 1 ? 'is' : 'are'
  return `${inCart} of ${lines.length} products from this order ${are} in your cart, at today's prices.`
}

/** Such as "Samsung Galaxy A56, Black", as the order sold it. */
const nameOf = ({ brand, name, choices }: BoughtLine): string =>
  choices === '' ? `${brand} ${name}` : `${brand} ${name}, ${choices}`

const FEWER = 'we do not have that many in stock just now.'

/**
 * What the page says of one line: why it could not go in, or what the shopper should know of it in the cart. Null for
 * a line that went in at its quantity, with enough in stock.
 */
export function noteOf(line: BoughtLine): string | null {
  const name = nameOf(line)
  switch (line.outcome) {
    case 'NOT_ON_SALE':
      return `${name}: no longer on sale.`
    case 'OUT_OF_STOCK':
      return `${name}: out of stock just now.`
    case 'CART_FULL':
      return `${name}: your cart is full. It holds at most ${MOST_LINES} different products.`
    case 'ALREADY_IN_CART':
      return line.fewerInStock
        ? `${name}: it was in your cart already, but ${FEWER}`
        : `${name}: it was in your cart already.`
    case 'PUT_IN':
      return line.fewerInStock ? `${name}: in your cart, but ${FEWER}` : null
  }
}
