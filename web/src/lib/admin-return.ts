import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'

/** What an admin sends to record a return asked for (#151), and the request as the API made it the first time. */
export type AdminReturnAsked = components['schemas']['AdminOrderReturnRequestAsked']
export type AdminReturnRequested = components['schemas']['AdminOrderReturnRequestedView']
/** Why the shopper asks: the owner's three reasons for a return. */
export type ReturnReason = AdminReturnAsked['reason']
/** What an admin sends to decline a return, and the decline as the API made it the first time. */
export type AdminDeclineAsked = components['schemas']['AdminOrderDeclineAsked']
export type AdminReturnDeclined = components['schemas']['AdminOrderReturnDeclinedView']

/**
 * An admin records that the shopper of a delivered order asked to return it, with the reason and a note for the shop.
 * It sends the status that the page showed, so it succeeds only while the order is still there, and one key for each
 * dialog, so a second press after a lost answer is the same request and gets the same answer.
 */
export function askReturnAsAdmin(
  number: string,
  asked: AdminReturnAsked,
  key: string,
): Promise<AdminReturnRequested> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/return-request', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/** An admin declines the return that an order waits for, with the reason that the shopper reads, as above. */
export function declineReturnAsAdmin(
  number: string,
  asked: AdminDeclineAsked,
  key: string,
): Promise<AdminReturnDeclined> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/return-decline', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}
