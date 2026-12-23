import type { Route } from 'next'
import { browserApi } from './api/browser'
import { unwrap } from './api/errors'
import type { components } from './api/schema'
import { PREVIEW } from './preview'

/** A payment that Razorpay's window can take: exactly what the API answered (#138). */
export type StartedPayment = components['schemas']['OrderPaymentView']

/** The page that pays one order online. It is the only page with Razorpay's script. */
export const payPageOf = (number: string): Route =>
  `/orders/${encodeURIComponent(number)}/pay` as Route

/**
 * Starts a payment of the shopper's own order, or gets the one that this key started. It sends no body: the API takes
 * the order's stored total, and no amount from this page counts.
 */
export const startPayment = (number: string, key: string): Promise<StartedPayment> =>
  unwrap(
    browserApi.POST('/api/v1/orders/{number}/payments', {
      params: { path: { number }, header: { 'Idempotency-Key': key } },
    }),
  )

/** What Razorpay's window gives the page when the shopper paid. #139 checks it on the server. */
export interface RazorpayPaid {
  razorpay_payment_id: string
  razorpay_order_id: string
  razorpay_signature: string
}

/** The options of Razorpay's window, as its documentation of Checkout names them. */
export interface WindowOptions {
  key: string
  order_id: string
  amount: number
  currency: string
  name: string
  description: string
  /** In seconds: the window closes itself then. */
  timeout: number
  handler: (paid: RazorpayPaid) => void
  modal: { ondismiss: () => void }
}

/** Razorpay's window, as its script makes it. */
export interface RazorpayWindow {
  open(): void
  close(): void
}

export type RazorpayScript = new (options: WindowOptions) => RazorpayWindow

/** Razorpay's script did not load: the page can try again, with the same payment. */
export class WindowNotLoaded extends Error {
  constructor() {
    super('Razorpay was not loaded')
    this.name = 'WindowNotLoaded'
  }
}

/**
 * The options for the window of this payment. Every amount and key is the API's. Nothing of the shopper goes to
 * Razorpay from here: whether the window fills in their name, email and phone waits for the owner (#138).
 */
export function windowOptions(
  number: string,
  started: StartedPayment,
  then: { paid: (paid: RazorpayPaid) => void; closed: () => void },
): WindowOptions {
  return {
    key: started.keyId,
    order_id: started.razorpayOrderId,
    amount: started.amountPaise,
    currency: started.currency,
    // The name that link previews show, until the shop's name is a setting (#352).
    name: PREVIEW.siteName,
    description: `Order ${number}`,
    timeout: started.secondsLeft,
    handler: then.paid,
    modal: { ondismiss: then.closed },
  }
}

declare global {
  interface Window {
    Razorpay?: RazorpayScript
  }
}

/**
 * Loads Razorpay's script once, from the address that the server's setting names. The page's security policy allows
 * that address and no other. A script that failed is removed, so that "Try again" loads it anew.
 */
export function loadRazorpay(address: string): Promise<RazorpayScript> {
  if (window.Razorpay) return Promise.resolve(window.Razorpay)
  return new Promise((loaded, failed) => {
    const script = document.createElement('script')
    script.src = address
    script.async = true
    script.onload = () =>
      window.Razorpay ? loaded(window.Razorpay) : failed(new WindowNotLoaded())
    script.onerror = () => {
      script.remove()
      failed(new WindowNotLoaded())
    }
    document.head.append(script)
  })
}

const UNTIL = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  hour: 'numeric',
  minute: '2-digit',
  hour12: true,
})

/**
 * Until when the order waits for its payment, as people in India read it, such as "10:40 am". Only after the page
 * has started, so the server never writes a text that the browser writes another way.
 */
export const readableUntil = (moment: string): string =>
  UNTIL.format(new Date(moment)).toLowerCase()
