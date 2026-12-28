import { describe, expect, it } from 'vitest'
import {
  averageInWords,
  filledBy,
  ratingInShort,
  ratingInWords,
  reviewsInWords,
  STATUS,
  starsInWords,
} from './review-words'

describe('the words of reviews', () => {
  it.each([
    [45, '4.5', 5],
    [43, '4.3', 4],
    [47, '4.7', 5],
    [15, '1.5', 2],
    [10, '1.0', 1],
    [50, '5.0', 5],
    [44, '4.4', 4],
  ])('writes %i tenths as %s, and fills %i stars', (tenths, words, stars) => {
    expect(averageInWords(tenths)).toBe(words)
    expect(filledBy(tenths)).toBe(stars)
  })

  it('counts in Indian words', () => {
    expect(starsInWords(1)).toBe('1 star')
    expect(starsInWords(4)).toBe('4 stars')
    expect(reviewsInWords(1)).toBe('1 review')
    expect(reviewsInWords(123456)).toBe('1,23,456 reviews')
  })

  // T1 of issue 396: the same numbers on the card as on the page of the product.
  it.each([
    [{ averageTenths: 10, count: 1 }, '1.0 (1)', '1.0 out of 5, from 1 review'],
    [{ averageTenths: 43, count: 12 }, '4.3 (12)', '4.3 out of 5, from 12 reviews'],
    [{ averageTenths: 50, count: 123456 }, '5.0 (1,23,456)', '5.0 out of 5, from 1,23,456 reviews'],
  ])('says %o in short and in a whole sentence', (rating, short, sentence) => {
    expect(ratingInShort(rating)).toBe(short)
    expect(ratingInWords(rating)).toBe(sentence)
  })

  it('says what each status means, in words a shopper knows', () => {
    expect(Object.values(STATUS).map(({ word }) => word)).toEqual([
      'Waiting to be checked',
      'Published',
      'Not published',
    ])
  })
})
