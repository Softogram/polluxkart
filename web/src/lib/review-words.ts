import type { components } from './api/schema'

type Status = components['schemas']['MyReviewOwn']['status']

/** An average such as 43 tenths, in words: "4.3". Whole numbers, so no rounding of a fraction can show. */
export function averageInWords(tenths: number): string {
  return `${Math.floor(tenths / 10)}.${tenths % 10}`
}

/** The stars that an average fills: 4.3 fills four, and 4.5 five. */
export const filledBy = (tenths: number): number => Math.floor((tenths + 5) / 10)

export const starsInWords = (stars: number): string => `${stars} ${stars === 1 ? 'star' : 'stars'}`

export const reviewsInWords = (count: number): string =>
  `${count.toLocaleString('en-IN')} ${count === 1 ? 'review' : 'reviews'}`

/** What the shopper reads about their own review. */
export const STATUS: Record<Status, { word: string; meaning: string }> = {
  PENDING: {
    word: 'Waiting to be checked',
    meaning: 'Others can read it once somebody at the shop has checked it.',
  },
  PUBLISHED: { word: 'Published', meaning: 'Everybody can read it on this page.' },
  REJECTED: {
    word: 'Not published',
    meaning: 'The shop did not publish it. If you change it, it is checked again.',
  },
}
