import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { formatPaise } from './format'

/** What an admin sends to pack an order (#149), and the packing as the API made it the first time. */
export type AdminPackAsked = components['schemas']['AdminOrderPackAsked']
export type AdminPacked = components['schemas']['AdminOrderPackedView']
/** What an admin sends to ship an order with a courier and a tracking number, and the shipping as the API made it. */
export type AdminShipAsked = components['schemas']['AdminOrderShipAsked']
export type AdminShipped = components['schemas']['AdminOrderShippedView']
/** A shipping that began: once it is written, the order can only be shipped, with this parcel. */
export type ShipRequest = components['schemas']['AdminOrderShipRequestView']
/**
 * What the parcel that may be shipped now is worth, tax included, and whether it leaves only with an e-way bill (#431):
 * the API decides both, from the shop's one limit.
 */
export type Consignment = components['schemas']['AdminOrderConsignmentView']
/** The shipping of a replacement as the API made it (#435): the move, its delivery challan and its parcel. */
export type AdminReplacementShipped = components['schemas']['AdminOrderReplacementShippedView']
/** What an admin sends to mark an order delivered (#150), and the delivery as the API made it the first time. */
export type AdminDeliverAsked = components['schemas']['AdminOrderDeliverAsked']
export type AdminDelivered = components['schemas']['AdminOrderDeliveredView']
/**
 * What an admin sends to record that the courier brought a shipped order back (#152), with the units of each line that
 * passed the check, and the recording as the API made it the first time.
 */
export type AdminSendBackAsked = components['schemas']['AdminOrderSendBackAsked']
export type AdminSentBack = components['schemas']['AdminOrderSentBackView']
/** The record of an order's cash, as the API made it the first time (#150). */
export type AdminCashCollected = components['schemas']['AdminOrderCashCollectedView']
/**
 * What an admin sends to correct the tracking number of a parcel on its way (#453): the status and the number that the
 * page showed, and the right number. The correction as the API made it the first time, with the parcel as it is now.
 */
export type AdminCorrectTrackingAsked = components['schemas']['AdminOrderTrackingCorrectionAsked']
export type AdminTrackingCorrected = components['schemas']['AdminOrderTrackingCorrectedView']
/** A parcel on its way whose number an admin may correct: the sale's, or the replacement's (#453). */
export type CorrectableParcel = NonNullable<
  components['schemas']['AdminOrderView']['correctableParcel']
>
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

/**
 * An admin ships the replacement of an order whose return was accepted with one (#435), with a courier and a tracking
 * number. The API issues its delivery challan, records its parcel, sells its units and moves the order, and the same
 * parcel finishes a shipping that stopped half way, also with another key. Nothing is charged or refunded.
 */
export function shipReplacementAsAdmin(
  number: string,
  asked: AdminShipAsked,
  key: string,
): Promise<AdminReplacementShipped> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/replacement-shipment', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin marks the replacement of an order delivered, once the courier says that it reached the shopper (#435). It
 * sends the status that the page showed, and one key for each dialog, as for a sale.
 */
export function deliverReplacementAsAdmin(
  number: string,
  asked: AdminDeliverAsked,
  key: string,
): Promise<AdminDelivered> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/replacement-delivery', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin marks a shipped order delivered, once the courier says that the parcel reached its shopper (#150). It sends
 * the status that the page showed, and one key for each dialog, so a second press after a lost answer is the same
 * delivery.
 */
export function deliverAsAdmin(
  number: string,
  asked: AdminDeliverAsked,
  key: string,
): Promise<AdminDelivered> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/delivery', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin corrects the tracking number of the parcel on its way, the sale's or the replacement's, which the status
 * says (#453). It sends the number that the page showed, so a number that somebody else corrected meanwhile is not
 * overwritten, and one key for each dialog, so a second press after a lost answer is the same correction and sends the
 * shopper one email.
 */
export function correctTrackingAsAdmin(
  number: string,
  asked: AdminCorrectTrackingAsked,
  key: string,
): Promise<AdminTrackingCorrected> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/tracking-number', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * An admin records that the courier paid the shop the cash of an order in cash, once it was delivered (#150). There is
 * nothing to send but the key: the cash is the order's total, and a second press with the same key records nothing.
 */
export function recordCashAsAdmin(number: string, key: string): Promise<AdminCashCollected> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/cash-collection', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
    }),
  )
}

/**
 * An admin records that the courier brought a shipped order back to the shop undelivered (#152), with how many units
 * of each line passed the check, in the order of the lines, and a note for the shop when any is written off. It sends
 * the status that the page showed, and one key for each dialog, so a second press after a lost answer is the same
 * recording.
 */
export function sendBackAsAdmin(
  number: string,
  asked: AdminSendBackAsked,
  key: string,
): Promise<AdminSentBack> {
  return unwrap(
    browserApi.POST('/api/v1/admin/orders/{number}/return-to-origin', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
      body: asked,
    }),
  )
}

/**
 * What becomes of the money, as the dialog before recording a parcel as come back says it. The amount is the API's
 * own: every payment that Razorpay took, delivery included, less one that went back by itself as paid twice.
 */
export function moneyAfterSendBack(order: {
  paymentMethod: 'ONLINE' | 'CASH_ON_DELIVERY'
  refundIfSentBackPaise?: number | null
}): string {
  if (order.paymentMethod === 'CASH_ON_DELIVERY')
    return 'It was to be paid in cash on delivery, so nothing goes back.'
  const back = order.refundIfSentBackPaise ?? 0
  if (back > 0)
    return `${formatPaise(back)} goes back to the shopper, delivery included, to the account or card that paid it.`
  return 'Razorpay took no money for it, so nothing goes back.'
}

/** The couriers that may carry a new parcel, in the order of the API's list. */
export function offered(couriers: readonly Courier[]): Courier[] {
  return couriers.filter(({ status }) => status === 'OFFERED')
}
