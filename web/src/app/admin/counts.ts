import { cache } from 'react'
import { ApiError } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { readAccount, readOrderSummary, readWaitingReviews, type OrderSummary } from './numbers'

type Account = components['schemas']['AccountView']

/** What the API says of an answer that it refused: nothing, because the frame shows without it. */
async function ifAny<T>(read: () => Promise<T>): Promise<T | null> {
  try {
    return await read()
  } catch (error) {
    if (error instanceof ApiError) return null
    throw error
  }
}

/** Who is signed in, once for the frame and the page, or nobody. */
export const accountIfAny = cache((): Promise<Account | null> => ifAny(readAccount))

/** The orders to pack, for the menu, or nothing when the API does not say. */
export const summaryIfAny = (): Promise<OrderSummary | null> => ifAny(readOrderSummary)

/** How many reviews wait, for the menu, or nothing when the API does not say. */
export const reviewsIfAny = async (): Promise<number | null> =>
  (await ifAny(readWaitingReviews))?.totalItems ?? null
