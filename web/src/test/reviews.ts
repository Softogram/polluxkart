import type { components } from '@/lib/api/schema'

type Item = components['schemas']['ReviewItem']
type Page = components['schemas']['ReviewPage']
type Own = components['schemas']['MyReviewOwn']
type AdminReview = components['schemas']['AdminReviewView']
type Summaries = components['schemas']['ReviewSummaries']

/** Made up, like everything here. Published reviews of the Galaxy A56, the newest first. */
export const ASHA: Item = {
  id: '0190a1b2-0000-7000-8000-0000000000a1',
  rating: 5,
  title: 'Lasts two days',
  text: 'The battery lasts two days.\n\nThe screen is bright outside.',
  shownAs: 'Asha',
  version: 'Black, 128 GB',
  publishedAt: '2026-12-20T09:35:00Z',
}

export const VIKRAM: Item = {
  id: '0190a1b2-0000-7000-8000-0000000000a2',
  rating: 4,
  title: 'Good, a little heavy',
  text: 'Good phone for the price.',
  shownAs: 'Vikram',
  version: '',
  publishedAt: '2026-12-18T18:40:00Z',
}

/** Three reviews: 5, 4 and 4 stars. */
export const THREE: Page = {
  summary: { count: 3, averageTenths: 43, perStar: [0, 0, 0, 2, 1] },
  items: [ASHA, VIKRAM],
  nextCursor: null,
}

export const NONE: Page = { summary: null, items: [], nextCursor: null }

/** What the API says about the cards of a list whose products have no published review (#396). */
export const NO_SUMMARIES: Summaries = { items: [] }

/** The same, when one of them has twelve reviews with 4.3 stars. */
export const twelveFor = ({ id }: { id: string }): Summaries => ({
  items: [{ product: id, count: 12, averageTenths: 43 }],
})

/** The review of the shopper of a test, written a moment ago. */
export const WAITING: Own = {
  rating: 4,
  title: 'Bright screen',
  text: 'Bright screen.\nGood battery.',
  shownAs: 'Priya',
  version: 'Black, 128 GB',
  status: 'PENDING',
  rejectionReason: null,
  writtenAt: '2026-12-27T10:00:00Z',
  changedAt: '2026-12-27T10:00:00Z',
  publishedAt: null,
}

/** Ten more reviews, each with its own id, as a second page has them. */
export function moreReviews(count: number, from: number): Item[] {
  return Array.from({ length: count }, (_, place) => ({
    ...VIKRAM,
    id: `0190a1b2-0000-7000-8000-${String(from + place).padStart(12, '0')}`,
    title: `Review ${from + place}`,
  }))
}

/** A review that waits for an admin (#161), as admins read it: a phone number in it, which no page may show. */
export const ASHA_WAITS: AdminReview = {
  id: '0190a1b2-0000-7000-8000-0000000000b1',
  productId: '0190a1b2-0000-7000-8000-0000000000c1',
  product: {
    id: '0190a1b2-0000-7000-8000-0000000000c1',
    name: 'Galaxy A56',
    brand: 'Samsung',
    slug: 'samsung-galaxy-a56',
  },
  version: 'Black, 128 GB',
  rating: 1,
  title: 'Stopped charging',
  text: 'It stopped charging after a week.\nCall me on 98765 43210.',
  shownAs: 'Asha',
  status: 'PENDING',
  rejectionReason: null,
  revision: 2,
  writtenAt: '2026-12-20T09:35:00Z',
  changedAt: '2026-12-26T10:00:00Z',
  publishedAt: null,
  decidedAt: null,
  decidedBy: null,
}

/** The same review once Ravi, an admin, did not publish it because of the phone number. */
export const ASHA_REJECTED: AdminReview = {
  ...ASHA_WAITS,
  status: 'REJECTED',
  rejectionReason: 'PERSONAL_DETAILS',
  decidedAt: '2026-12-27T10:00:00Z',
  decidedBy: 'ravi',
}

/** A review that Ravi published. */
export const VIKRAM_PUBLISHED: AdminReview = {
  ...ASHA_WAITS,
  id: '0190a1b2-0000-7000-8000-0000000000b2',
  rating: 4,
  title: 'Good, a little heavy',
  text: 'Good phone for the price.',
  shownAs: 'Vikram',
  status: 'PUBLISHED',
  revision: 1,
  changedAt: '2026-12-18T18:40:00Z',
  publishedAt: '2026-12-19T09:00:00Z',
  decidedAt: '2026-12-19T09:00:00Z',
  decidedBy: 'ravi',
}
