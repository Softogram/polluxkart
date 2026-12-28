import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'

export type AdminPublication = components['schemas']['AdminReviewPublication']
export type AdminRejection = components['schemas']['AdminReviewRejection']
export type AdminReview = components['schemas']['AdminReviewView']

/**
 * An admin publishes a review (#161), with the status and the revision that their page showed. The same publication
 * twice answers the same, so a second press after an answer that never came does no harm.
 */
export function publishAsAdmin(id: string, asked: AdminPublication): Promise<AdminReview> {
  return unwrap(
    browserApi.PUT('/api/v1/admin/reviews/{id}/publication', {
      params: { path: { id } },
      body: asked,
    }),
  )
}

/** An admin does not publish a review, or takes it down, or gives it another reason. */
export function rejectAsAdmin(id: string, asked: AdminRejection): Promise<AdminReview> {
  return unwrap(
    browserApi.PUT('/api/v1/admin/reviews/{id}/rejection', {
      params: { path: { id } },
      body: asked,
    }),
  )
}
