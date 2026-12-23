// @vitest-environment jsdom
import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { StrictMode } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { openAnew } from '@/lib/open-anew'
import type { WindowOptions } from '@/lib/payments'
import { standInApi } from '@/test/api'
import { REPORT, SCRIPT, STARTED } from '@/test/payments'
import { Pay } from './Pay'

vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn(() => new Promise(() => {})) }))

const PAYMENTS = '/api/v1/orders/{number}/payments'
const VERIFY = '/api/v1/orders/{number}/payments/verify'

/** Razorpay's window as its script makes it: what it was opened with, and how often. */
const windows: { options: WindowOptions; opened: number; closed: number }[] = []

class FakeRazorpay {
  private readonly seen: (typeof windows)[number]
  constructor(options: WindowOptions) {
    this.seen = { options, opened: 0, closed: 0 }
    windows.push(this.seen)
  }
  open() {
    this.seen.opened += 1
  }
  close() {
    this.seen.closed += 1
  }
}

beforeEach(() => {
  windows.length = 0
  window.Razorpay = FakeRazorpay
})

afterEach(() => {
  cleanup()
  vi.mocked(openAnew).mockClear()
  vi.useRealTimers()
  delete window.Razorpay
  document.head.querySelectorAll('script').forEach((script) => script.remove())
})

const paying = () => render(<Pay number="PK2612-00043" script={SCRIPT} />)
const posts = (api: ReturnType<typeof standInApi>) =>
  api.calls.filter((call) => call.startsWith('POST'))

describe('the page that pays an order', () => {
  // W2
  it("opens Razorpay's window once, with the payment that it asked for once", async () => {
    const api = standInApi()
    api.answers('post', PAYMENTS, STARTED)

    paying()

    await vi.waitFor(() => expect(windows).toHaveLength(1))
    expect(windows[0]!.opened).toBe(1)
    expect(windows[0]!.options).toMatchObject({
      key: STARTED.keyId,
      order_id: STARTED.razorpayOrderId,
      amount: STARTED.amountPaise,
      timeout: STARTED.secondsLeft,
    })
    expect(posts(api)).toEqual(['POST /api/v1/orders/PK2612-00043/payments'])
    expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Pay for your order')
  })

  // W3, and W17 of #139
  it('opens the confirmation anew only once the API says that the order is paid', async () => {
    const api = standInApi()
    api.answers('post', PAYMENTS, STARTED)
    api.answers('post', VERIFY, { state: 'PAID' })
    paying()
    await vi.waitFor(() => expect(windows).toHaveLength(1))

    act(() => windows[0]!.options.handler(REPORT))

    const heading = screen.getByRole('heading', { level: 1 })
    expect(heading.textContent).toBe('Checking your payment')
    expect(document.activeElement).toBe(heading)
    expect(openAnew).not.toHaveBeenCalled()
    await vi.waitFor(() =>
      expect(openAnew).toHaveBeenCalledExactlyOnceWith('/orders/PK2612-00043/confirmation'),
    )
    expect(screen.getByRole('status').textContent).toContain('Thank you, your payment is through')
    expect(posts(api)).toEqual([
      'POST /api/v1/orders/PK2612-00043/payments',
      'POST /api/v1/orders/PK2612-00043/payments/verify',
    ])
  })

  // W22 of #139
  it('checks a payment that was made, also when the window closes after it and the time is over', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const api = standInApi()
    api.answers('post', PAYMENTS, { ...STARTED, secondsLeft: 3 })
    api.answers('post', VERIFY, { state: 'WAITING' })
    paying()
    await vi.waitFor(() => expect(windows).toHaveLength(1))

    act(() => windows[0]!.options.handler(REPORT))
    act(() => windows[0]!.options.modal.ondismiss())
    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Checking your payment')
    await act(() => vi.advanceTimersByTimeAsync(4000))

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Checking your payment')
    expect(screen.queryByRole('button')).toBeNull()
  })

  // W23 of #139
  it('opens no window while a payment of the order is checked', async () => {
    standInApi().refuses('post', PAYMENTS, 'payment_being_checked', 409)
    paying()

    const heading = await screen.findByRole('heading', { name: 'We are checking your payment' })

    expect(document.activeElement).toBe(heading)
    expect(document.body.textContent).toContain('Please do not pay again.')
    expect(screen.queryByRole('button')).toBeNull()
    expect(screen.getByRole('link', { name: 'See your order' })).toBeDefined()
    expect(windows).toHaveLength(0)
  })

  // W4, W10
  it('offers the same window again once it was closed, without asking the API', async () => {
    const api = standInApi()
    api.answers('post', PAYMENTS, STARTED)
    paying()
    await vi.waitFor(() => expect(windows).toHaveLength(1))

    act(() => windows[0]!.options.modal.ondismiss())

    const heading = screen.getByRole('heading', { level: 1 })
    expect(heading.textContent).toBe('You closed the payment window')
    expect(document.activeElement).toBe(heading)
    expect(document.body.textContent).toContain('Your order waits for its payment until 10:40 am.')
    expect(screen.getByRole('link', { name: 'See your order' }).getAttribute('href')).toBe(
      '/account/orders/PK2612-00043',
    )

    await userEvent.click(screen.getByRole('button', { name: 'Pay ₹60,047.50' }))

    expect(windows).toHaveLength(1)
    expect(windows[0]!.opened).toBe(2)
    expect(posts(api)).toHaveLength(1)
  })

  // W5
  it('tries again with a new key after Razorpay could not be reached', async () => {
    const api = standInApi()
    api.refuses('post', PAYMENTS, 'payment_unavailable', 503)
    paying()

    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toContain(
      'We could not reach our payment partner just now. Your order is saved, and nothing was charged.',
    )
    expect(alert.textContent).toContain('request-1')
    expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }))
    api.answers('post', PAYMENTS, STARTED)

    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    await vi.waitFor(() => expect(windows).toHaveLength(1))
    expect(api.keys).toHaveLength(2)
    expect(api.keys[1]).not.toBe(api.keys[0])
  })

  // W6
  it('tries again with the same key after a failure that may have started the payment', async () => {
    const api = standInApi()
    api.refuses('post', PAYMENTS, 'internal_error', 500)
    paying()

    await screen.findByRole('alert')
    api.answers('post', PAYMENTS, STARTED)
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    await vi.waitFor(() => expect(windows).toHaveLength(1))
    expect(api.keys).toHaveLength(2)
    expect(api.keys[1]).toBe(api.keys[0])
  })

  // W7
  it.each([
    ['order_not_awaiting_payment', 'This order does not wait for a payment'],
    ['payment_too_late', 'The time to pay this order is over, and nothing was charged.'],
    ['payment_attempts_used_up', 'This order cannot be paid here any more'],
  ] as const)('says why %s cannot be paid, and offers no try again', async (code, said) => {
    standInApi().refuses('post', PAYMENTS, code, 409)
    paying()

    const heading = await screen.findByRole('heading', { name: 'This order cannot be paid here' })

    expect(document.activeElement).toBe(heading)
    expect(document.body.textContent).toContain(said)
    expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull()
    expect(screen.getByRole('link', { name: 'See your order' })).toBeDefined()
    expect(windows).toHaveLength(0)
  })

  // W8
  it("loads Razorpay's script again after it did not load, with the same payment", async () => {
    delete window.Razorpay
    const api = standInApi()
    api.answers('post', PAYMENTS, STARTED)
    paying()
    await vi.waitFor(() => expect(document.head.querySelector('script')).not.toBeNull())
    act(() => {
      document.head.querySelector('script')!.dispatchEvent(new Event('error'))
    })

    expect((await screen.findByRole('alert')).textContent).toContain(
      'We could not load the payment window.',
    )
    window.Razorpay = FakeRazorpay
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    await vi.waitFor(() => expect(windows).toHaveLength(1))
    expect(api.keys[1]).toBe(api.keys[0])
  })

  // W9
  it('offers nothing to pay once the time is over', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    standInApi().answers('post', PAYMENTS, { ...STARTED, secondsLeft: 2 })
    paying()
    await vi.waitFor(() => expect(windows).toHaveLength(1))
    act(() => windows[0]!.options.modal.ondismiss())
    expect(screen.getByRole('button', { name: 'Pay ₹60,047.50' })).toBeDefined()

    await act(() => vi.advanceTimersByTimeAsync(2000))

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('The time to pay is over')
    expect(screen.queryByRole('button')).toBeNull()
    expect(windows[0]!.closed).toBe(1)
  })

  // W9
  it("stays over when Razorpay's own window says it closed after the time", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    standInApi().answers('post', PAYMENTS, { ...STARTED, secondsLeft: 2 })
    paying()
    await vi.waitFor(() => expect(windows).toHaveLength(1))

    await act(() => vi.advanceTimersByTimeAsync(2000))
    act(() => windows[0]!.options.modal.ondismiss())

    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('The time to pay is over')
    expect(screen.queryByRole('button')).toBeNull()
  })

  // W2: React runs the start of a page twice while it is developed, and the page asks once.
  it('asks once and opens one window in strict mode', async () => {
    const api = standInApi()
    api.answers('post', PAYMENTS, STARTED)

    render(
      <StrictMode>
        <Pay number="PK2612-00043" script={SCRIPT} />
      </StrictMode>,
    )

    await vi.waitFor(() => expect(windows).toHaveLength(1))
    expect(windows[0]!.opened).toBe(1)
    expect(posts(api)).toHaveLength(1)
  })
})
