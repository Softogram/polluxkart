import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'

/** What an admin sends to pack an order (#149), and the packing as the API made it the first time. */
export type AdminPackAsked = components['schemas']['AdminOrderPackAsked']
export type AdminPacked = components['schemas']['AdminOrderPackedView']
/** What an admin sends to ship an order with a courier and a tracking number, and the shipping as the API made it. */
export type AdminShipAsked = components['schemas']['AdminOrderShipAsked']
export type AdminShipped = components['schemas']['AdminOrderShippedView']
/** A shipping that began: once it is written, the order can only be shipped, with this parcel. */
export type ShipRequest = components['schemas']['AdminOrderShipRequestView']
/** A courier as the admin's list gives it. */
export type Courier = Pick<components['schemas']['CourierAdminView'], 'id' | 'name' | 'status'>

/**
 * An admin packs a confirmed order. It sends the status that the page showed, so the packing succeeds only while the
 * order is still there, and one key for each dialog, so a second press after a lost answer is the same packing.
 */
export function packAsAdmin(
  number: string,
  asked: AdminPackAsked,
  key: string,
): Promise<AdminPacked> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/packing', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin ships a packed order. The API issues its invoice, records the parcel, sells its units and moves it, and
 * the same parcel finishes a shipping that stopped half way, also with another key.
 */
export function shipAsAdmin(
  number: string,
  asked: AdminShipAsked,
  key: string,
): Promise<AdminShipped> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/shipment', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/** The couriers that may carry a new parcel, in the order of the API's list. */
export function offered(couriers: readonly Courier[]): Courier[] {
  return couriers.filter(({ status }) => status === 'OFFERED')
}
