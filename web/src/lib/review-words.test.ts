import { describe, expect, it } from 'vitest'
import { averageInWords, filledBy, reviewsInWords, STATUS, starsInWords } from './review-words'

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

  it('says what each status means, in words a shopper knows', () => {
    expect(Object.values(STATUS).map(({ word }) => word)).toEqual([
      'Waiting to be checked',
      'Published',
      'Not published',
    ])
  })
})
