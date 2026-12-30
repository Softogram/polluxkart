/** What a shopper reads: 2999900 paise are ₹29,999, and 12999950 are ₹1,29,999.50. */
export function formatPaise(paise: number): string {
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: paise % 100 === 0 ? 0 : 2,
  }).format(paise / 100)
}

/** What stands in a field for an amount: 29999, or 29999.50. */
export const amountOf = (paise: number): string =>
  paise % 100 === 0 ? String(paise / 100) : (paise / 100).toFixed(2)

/** For programs of others, which all read the same form: always with paise, such as 29999.00. */
export const rupeesOf = (paise: number): string => (paise / 100).toFixed(2)

/** The other way round, also from "29,999". */
export const paiseOf = (amount: string): number =>
  Math.round(Number(amount.replaceAll(',', '')) * 100)

/** For the pattern of such a field: up to one crore rupees, with or without paise. */
export const AMOUNT = '[0-9][0-9,]{0,10}([.][0-9]{1,2})?'

/**
 * An e-way bill number in groups of four, as the portal prints it, so that an admin can compare the two (#431). The
 * API keeps the twelve digits without spaces.
 */
export function readableEwayBill(number: string): string {
  return number.replace(/(\d{4})(?=\d)/g, '$1 ')
}
