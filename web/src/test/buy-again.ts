import type { BoughtAgain, BoughtLine } from '@/lib/buy-again'

/** The lines of the order of src/test/orders.ts, and a third, as "Buy again" names them. */
export const PHONE: BoughtLine = {
  name: 'Galaxy A56',
  brand: 'Samsung',
  choices: 'Black, 128 GB',
  quantity: 2,
  outcome: 'PUT_IN',
  fewerInStock: false,
}

export const CASE: BoughtLine = {
  name: 'Clear Case',
  brand: 'Spigen',
  choices: '',
  quantity: 1,
  outcome: 'PUT_IN',
  fewerInStock: false,
}

export const CHARGER: BoughtLine = {
  name: '25W Charger',
  brand: 'Samsung',
  choices: 'White',
  quantity: 1,
  outcome: 'PUT_IN',
  fewerInStock: false,
}

/** The answer for these lines, with the counts that the API works out. */
export const boughtOf = (...lines: BoughtLine[]): BoughtAgain => {
  const inCart = lines.filter(
    ({ outcome }) => outcome === 'PUT_IN' || outcome === 'ALREADY_IN_CART',
  ).length
  return { lines, inCart, leftOut: lines.length - inCart }
}
