// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import { REPORT, SCRIPT, STARTED } from '@/test/payments'
import {
  loadRazorpay,
  payPageOf,
  readableUntil,
  startPayment,
  verifyPayment,
  windowOptions,
  WindowNotLoaded,
} from './payments'

afterEach(() => {
  delete window.Razorpay
  document.head.querySelectorAll('script').forEach((script) => script.remove())
})

describe('starting a payment', () => {
  // W1
  it('asks for the order of its number with the key, the token and no body', async () => {
    const api = standInApi()
    api.answers('post', '/api/v1/orders/{number}/payments', STARTED)

    expect(await startPayment('PK2612-00043', 'the-key-of-this-visit')).toEqual(STARTED)

    expect(api.calls).toEqual(['GET /api/v1/csrf', 'POST /api/v1/orders/PK2612-00043/payments'])
    expect(api.keys).toEqual(['the-key-of-this-visit'])
    expect(api.sent, 'no amount from the page').toEqual([])
  })

  it('leads to the page of its order', () => {
    expect(payPageOf('PK2612-00043')).toBe('/orders/PK2612-00043/pay')
  })
})

describe('checking a payment', () => {
  // W16
  it('sends what the window reported, without the Razorpay order that it names', async () => {
    const api = standInApi()
    api.answers('post', '/api/v1/orders/{number}/payments/verify', { state: 'PAID' })

    expect(await verifyPayment('PK2612-00043', REPORT)).toEqual({ state: 'PAID' })

    expect(api.calls).toEqual([
      'GET /api/v1/csrf',
      'POST /api/v1/orders/PK2612-00043/payments/verify',
    ])
    expect(api.sent).toEqual([
      {
        razorpayPaymentId: REPORT.razorpay_payment_id,
        razorpaySignature: REPORT.razorpay_signature,
      },
    ])
  })
})

describe("Razorpay's window", () => {
  // W2
  it("is opened with the API's answer, the shop's name and the order's number, and nothing of the shopper", () => {
    const paid = vi.fn()
    const closed = vi.fn()

    const options = windowOptions('PK2612-00043', STARTED, { paid, closed })

    expect(Object.keys(options).sort()).toEqual(
      [
        'amount',
        'currency',
        'description',
        'handler',
        'key',
        'modal',
        'name',
        'order_id',
        'timeout',
      ].sort(),
    )
    expect(options).toMatchObject({
      key: 'rzp_test_StandInOnly000',
      order_id: 'order_Qs9vE2kXb1T0aZ',
      amount: 6004750,
      currency: 'INR',
      name: SHOP_NAME,
      description: 'Order PK2612-00043',
      timeout: 1385,
    })
    expect(options).not.toHaveProperty('prefill')
    expect(options.handler).toBe(paid)
    expect(options.modal).toEqual({ ondismiss: closed })
    // The key is the API's, whichever it is, and never one that the page knows itself.
    expect(
      windowOptions(
        'PK2612-00043',
        { ...STARTED, keyId: 'rzp_test_MadeUpAnother00' },
        { paid, closed },
      ).key,
    ).toBe('rzp_test_MadeUpAnother00')
  })

  it('says until when the order waits, as people in India read it', () => {
    expect(readableUntil('2026-12-23T05:10:00Z')).toBe('10:40 am')
  })
})

describe("Razorpay's script", () => {
  it('loads once, from the address of the setting', async () => {
    const loading = loadRazorpay(SCRIPT)
    const script = document.head.querySelector('script')!
    expect(script.src).toBe(SCRIPT)
    class Razorpay {
      open() {}
      close() {}
    }
    window.Razorpay = Razorpay
    script.dispatchEvent(new Event('load'))

    expect(await loading).toBe(Razorpay)
    expect(await loadRazorpay(SCRIPT)).toBe(Razorpay)
    expect(document.head.querySelectorAll('script')).toHaveLength(1)
  })

  // W8
  it('that did not load is taken away, so that the next try loads it anew', async () => {
    const loading = loadRazorpay(SCRIPT)
    document.head.querySelector('script')!.dispatchEvent(new Event('error'))

    await expect(loading).rejects.toBeInstanceOf(WindowNotLoaded)
    expect(document.head.querySelectorAll('script')).toHaveLength(0)
  })
})
