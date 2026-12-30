import { expect, it } from 'vitest'
import { AMOUNT, amountOf, formatPaise, paiseOf, readableEwayBill, rupeesOf } from './format'

it('writes an amount the way people in India read it', () => {
  expect(formatPaise(29_999_00)).toBe('₹29,999')
  expect(formatPaise(1_29_999_50)).toBe('₹1,29,999.50')
  expect(formatPaise(5)).toBe('₹0.05')
})

// The same table stands in api/notification's FormatsTest, so an email writes an amount as the website does.
it.each([
  [0, '₹0'],
  [1, '₹0.01'],
  [99, '₹0.99'],
  [100, '₹1'],
  [99900, '₹999'],
  [100000, '₹1,000'],
  [2999900, '₹29,999'],
  [12999950, '₹1,29,999.50'],
  [10000000, '₹1,00,000'],
  [1000000000, '₹1,00,00,000'],
  [99999999999, '₹99,99,99,999.99'],
])('writes %i paise as %s, as an email does', (paise, written) => {
  expect(formatPaise(paise)).toBe(written)
})

it('reads back what it wrote into a field', () => {
  for (const paise of [1, 10, 99, 100, 29_999_00, 1_29_999_50, 1_00_00_000_00]) {
    expect(paiseOf(amountOf(paise))).toBe(paise)
  }
})

it('writes every amount in the one form that programs read', () => {
  const amounts = [5, 10, 100, 29_999_00, 1_29_999_50, 1_00_00_000_00]
  expect(amounts.map(rupeesOf)).toEqual([
    ...['0.05', '0.10', '1.00', '29999.00', '129999.50', '10000000.00'],
  ])
})

it('reads an amount with commas, and never loses a paisa', () => {
  expect(paiseOf('1,29,999.99')).toBe(1_29_999_99)
  // A computer stores 1.15 as a little less than that.
  expect(paiseOf('1.15')).toBe(115)
})

it('lets only an amount into a field', () => {
  const field = new RegExp(`^(?:${AMOUNT})$`, 'v')
  for (const amount of ['0', '29999', '29,999', '1,29,999.5']) expect(amount).toMatch(field)
  for (const text of ['', ',', '-5', '1.999', '₹5', '5 rupees', '1e5'])
    expect(text).not.toMatch(field)
})

// W4 of docs/design/test/issue-431-e-way-bills.md
it('writes an e-way bill number in groups of four, as the portal prints it', () => {
  expect(readableEwayBill('431000000001')).toBe('4310 0000 0001')
  expect(readableEwayBill('4310')).toBe('4310')
})
