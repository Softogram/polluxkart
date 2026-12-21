import { describe, expect, it } from 'vitest'
import { BLACK, CASE, GONE, cartOf } from '@/test/cart'
import { changedNote, newNotices, priceNote, stockNote, uncheckedNote, type CartLine } from './cart'

const UP: CartLine = { ...BLACK, priceChange: 'UP', priceSeenPaise: 2799900 }
const DOWN: CartLine = { ...BLACK, priceChange: 'DOWN', priceSeenPaise: 3199950 }
const SHORT: CartLine = { ...BLACK, quantity: 3, stock: 'SHORT_OF_STOCK' }
const OUT: CartLine = { ...CASE, stock: 'OUT_OF_STOCK' }
const UNCHECKED: CartLine = { ...CASE, stock: 'NOT_CHECKED' }

describe('the notice of a price', () => {
  it('says both prices as the API gives them, up or down', () => {
    expect(priceNote(UP)).toBe('The price went up from ₹27,999 to ₹29,999 since you chose it.')
    expect(priceNote(DOWN)).toBe(
      'The price went down from ₹31,999.50 to ₹29,999 since you chose it.',
    )
  })

  it('is not there when the price is the same, or the line is not on sale', () => {
    expect(priceNote(BLACK)).toBeNull()
    expect(priceNote(GONE)).toBeNull()
    // Without the other price, there is nothing true to say.
    expect(priceNote({ ...BLACK, priceChange: 'UP', priceSeenPaise: null })).toBeNull()
  })
})

describe('the notice of stock', () => {
  it('says what to do, and never how many there are', () => {
    expect(stockNote(OUT)).toBe('Out of stock just now. It cannot be ordered until it is back.')
    expect(stockNote(SHORT)).toBe(
      'We do not have 3 of this in stock just now. Choose fewer, or remove it.',
    )
  })

  it('is not there when the line can be ordered, when nobody could check, or for a line not on sale', () => {
    expect(stockNote(BLACK)).toBeNull()
    expect(stockNote(UNCHECKED)).toBeNull()
    expect(stockNote(GONE)).toBeNull()
  })
})

describe('above the lines', () => {
  it('counts every line that changed since the shopper chose it', () => {
    expect(changedNote(cartOf([UP, BLACK]))).toBe(
      '1 thing in your cart has changed since you chose it. Its line says how.',
    )
    expect(changedNote(cartOf([UP, SHORT, OUT, GONE, CASE]))).toBe(
      '4 things in your cart have changed since you chose them. Their lines say how.',
    )
    expect(changedNote(cartOf([BLACK, CASE, UNCHECKED]))).toBeNull()
    expect(
      changedNote(cartOf([{ ...BLACK, mergedQuantity: 4 }])),
      'a merge says so on its line, and changed nothing that the shopper chose',
    ).toBeNull()
  })

  it('says once that nobody could check the stock, and never "in stock"', () => {
    const said = uncheckedNote(cartOf([UNCHECKED, { ...BLACK, stock: 'NOT_CHECKED' }]))

    expect(said).toBe(
      'We could not check the stock just now, so your cart does not say what is out of stock. Open it again in a moment.',
    )
    expect(said).not.toMatch(/\bin stock\b/)
    expect(uncheckedNote(cartOf([BLACK, OUT, GONE]))).toBeNull()
  })
})

describe('what an answer brings', () => {
  it('is every notice that the page did not show before, with the name of its line', () => {
    const before = cartOf([BLACK, { ...CASE, priceChange: 'UP', priceSeenPaise: 89900 }])
    const after = cartOf([SHORT, { ...CASE, priceChange: 'UP', priceSeenPaise: 89900 }])

    expect(newNotices(before, after)).toEqual([
      'Galaxy A56: We do not have 3 of this in stock just now. Choose fewer, or remove it.',
    ])
  })

  it('reads a notice again when it says something else than before', () => {
    expect(
      newNotices(
        cartOf([SHORT]),
        cartOf([{ ...SHORT, quantity: 4, priceChange: 'DOWN', priceSeenPaise: 3199950 }]),
      ),
    ).toEqual([
      'Galaxy A56: The price went down from ₹31,999.50 to ₹29,999 since you chose it.',
      'Galaxy A56: We do not have 4 of this in stock just now. Choose fewer, or remove it.',
    ])
  })

  it('includes that nobody could check the stock, once', () => {
    expect(newNotices(cartOf([BLACK]), cartOf([{ ...BLACK, stock: 'NOT_CHECKED' }]))).toEqual([
      'We could not check the stock just now, so your cart does not say what is out of stock. Open it again in a moment.',
    ])
  })

  it('is nothing when nothing new came, and nothing for a notice that went', () => {
    expect(newNotices(cartOf([UP, OUT]), cartOf([UP, OUT]))).toEqual([])
    expect(newNotices(cartOf([UP, OUT]), cartOf([BLACK, CASE]))).toEqual([])
  })
})
