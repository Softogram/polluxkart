import type { components } from './api/schema'

type Status = components['schemas']['MyReviewOwn']['status']
export type Reason = NonNullable<components['schemas']['MyReviewOwn']['rejectionReason']>

/** The sums of published reviews. There is none without a published review, never one with a count of 0. */
export type Rating = Pick<components['schemas']['ReviewCardSummary'], 'averageTenths' | 'count'>

/** An average such as 43 tenths, in words: "4.3". Whole numbers, so no rounding of a fraction can show. */
export function averageInWords(tenths: number): string {
  return `${Math.floor(tenths / 10)}.${tenths % 10}`
}

/** The stars that an average fills: 4.3 fills four, and 4.5 five. */
export const filledBy = (tenths: number): number => Math.floor((tenths + 5) / 10)

export const starsInWords = (stars: number): string => `${stars} ${stars === 1 ? 'star' : 'stars'}`

export const reviewsInWords = (count: number): string =>
  `${count.toLocaleString('en-IN')} ${count === 1 ? 'review' : 'reviews'}`

/** The whole sentence beside the stars, and for a screen reader where only the short form fits. */
export const ratingInWords = ({ averageTenths, count }: Rating): string =>
  `${averageInWords(averageTenths)} out of 5, from ${reviewsInWords(count)}`

/** The same as short as the card of a product needs it on a phone: "4.3 (12)". */
export const ratingInShort = ({ averageTenths, count }: Rating): string =>
  `${averageInWords(averageTenths)} (${count.toLocaleString('en-IN')})`

/** What the shopper reads about their own review. */
export const STATUS: Record<Status, { word: string; meaning: string }> = {
  PENDING: {
    word: 'Waiting to be checked',
    meaning: 'Others can read it once somebody at the shop has checked it.',
  },
  PUBLISHED: { word: 'Published', meaning: 'Everybody can read it on this page.' },
  REJECTED: {
    word: 'Not published',
    meaning: 'If you change it, it is checked again.',
  },
}

/**
 * Why the shop does not publish a review (#161): the only four reasons, all about its words, in the words of admins and
 * of the shopper. Few stars or a complaint are never one, so none is here. A new one in the API fails the type check
 * until it has words here.
 */
export const REASONS: Record<Reason, { label: string; because: string }> = {
  ABUSIVE: {
    label: 'Abusive, hateful or obscene words',
    because: 'it has abusive, hateful or obscene words',
  },
  PERSONAL_DETAILS: {
    label: 'Personal details, such as a phone number, an email or an address',
    because: 'it has personal details, such as a phone number, an email or an address',
  },
  NOT_ABOUT_THE_PRODUCT: {
    label: 'Not about this product',
    because: 'it is not about this product',
  },
  ADVERTISING: {
    label: 'Advertising, or a link',
    because: 'it advertises something, or has a link',
  },
}

/** What the shopper reads about a review that the shop did not publish, with its reason. */
export function notPublishedBecause(reason: Reason | null | undefined): string {
  return reason
    ? `The shop did not publish it, because ${REASONS[reason].because}.`
    : 'The shop did not publish it.'
}

/** Under the choice of a reason, so that no admin hides an honest review. */
export const NEVER_A_REASON =
  'Few stars, a complaint, or a bad word about the shop, the delivery or the price are not a reason. Publish those.'

/** Before the shopper writes: the rules of the shop, written down in advance, as IS 19000 asks. */
export const WHAT_IS_PUBLISHED =
  'Every review is read before it is published, good or bad. A review is not published only when it has abusive words, personal details, advertising or a link, or when it is not about this product.'
