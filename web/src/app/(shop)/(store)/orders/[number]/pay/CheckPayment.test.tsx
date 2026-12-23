// @vitest-environment jsdom
import { act, cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { openAnew } from '@/lib/open-anew'
import { standInApi } from '@/test/api'
import { REPORT } from '@/test/payments'
import { CheckPayment } from './CheckPayment'

vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn(() => new Promise(() => {})) }))

const VERIFY = '/api/v1/orders/{number}/payments/verify'
const CHECKING = 'Checking your payment'
const STILL = 'Your payment is still being checked'

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  cleanup()
  vi.mocked(openAnew).mockClear()
  vi.useRealTimers()
})

const checking = () => render(<CheckPayment number="PK2612-00043" report={REPORT} />)
const title = () => screen.getByRole('heading', { level: 1 }).textContent
const pass = (seconds: number) => act(() => vi.advanceTimersByTimeAsync(seconds * 1000))
const posts = (api: ReturnType<typeof standInApi>) =>
  api.calls.filter((call) => call.startsWith('POST')).length

/** The API cannot be reached at all. */
const unreachable = () =>
  vi.stubGlobal('fetch', async (request: Request) => {
    if (request.method === 'GET') return Response.json({ token: 'token-1' })
    asked.push(await request.json())
    throw new TypeError('Failed to fetch')
  })
const asked: unknown[] = []

describe('a payment that the window reported', () => {
  // W18
  it('is asked for again by itself after two seconds, until it is paid', async () => {
    const api = standInApi()
    api.answers('post', VERIFY, { state: 'WAITING' })
    checking()
    await pass(1.9)
    expect(posts(api)).toBe(1)
    api.answers('post', VERIFY, { state: 'PAID' })

    await pass(0.2)

    expect(posts(api)).toBe(2)
    expect(openAnew).toHaveBeenCalledExactlyOnceWith('/orders/PK2612-00043/confirmation')
    expect(title()).toBe('Thank you, your payment is through')
  })

  // W19
  it.each([
    ['WAITING', null],
    ['payment_check_unavailable', 503],
    ['service_unavailable', 503],
  ] as const)('is asked for four times while the answer is %s', async (answer, status) => {
    const api = standInApi()
    if (status === null) api.answers('post', VERIFY, { state: answer })
    else api.refuses('post', VERIFY, answer, status)
    checking()

    await pass(0)
    for (const [seconds, times] of [
      [2, 2],
      [4, 3],
    ] as const) {
      await pass(seconds - 0.1)
      expect(posts(api)).toBe(times - 1)
      await pass(0.1)
      expect(posts(api)).toBe(times)
      expect(title()).toBe(CHECKING)
    }
    await pass(7.9)
    expect(posts(api)).toBe(3)
    expect(title()).toBe(CHECKING)
    await pass(0.1)

    expect(posts(api)).toBe(4)
    expect(title()).toBe(STILL)
    expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }))
    expect(document.body.textContent).toContain('Please do not pay again.')
    expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
      'Check again',
    ])
    expect(screen.getByRole('link', { name: 'See your order' }).getAttribute('href')).toBe(
      '/account/orders/PK2612-00043',
    )
    await pass(60)
    expect(posts(api), 'and no more by itself').toBe(4)
    expect(openAnew).not.toHaveBeenCalled()
  })

  // W19
  it('is asked for again with the same report on "Check again"', async () => {
    asked.length = 0
    unreachable()
    checking()
    await pass(14)
    expect(title()).toBe(STILL)
    expect(asked).toHaveLength(4)

    act(() => screen.getByRole('button', { name: 'Check again' }).click())
    expect(title()).toBe(CHECKING)
    await pass(14)

    expect(asked).toHaveLength(8)
    const sent = {
      razorpayPaymentId: REPORT.razorpay_payment_id,
      razorpaySignature: REPORT.razorpay_signature,
    }
    expect(asked).toEqual(Array(8).fill(sent))
    vi.unstubAllGlobals()
  })

  // W20
  it.each([
    [
      'payment_not_verified',
      400,
      'We could not confirm this payment',
      'If money left your account, please do not pay again',
    ],
    ['payment_being_checked', 409, 'We are checking your payment', 'Please do not pay again.'],
  ] as const)(
    'that the API answers with %s offers nothing to pay or try',
    async (code, status, said, why) => {
      const api = standInApi()
      api.refuses('post', VERIFY, code, status)
      checking()

      await pass(60)

      expect(title()).toBe(said)
      expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }))
      expect(document.body.textContent).toContain(why)
      expect(screen.queryByRole('button')).toBeNull()
      expect(screen.getByRole('link', { name: 'See your order' })).toBeDefined()
      expect(posts(api)).toBe(1)
      expect(openAnew).not.toHaveBeenCalled()
    },
  )

  // W21
  it('can be checked again after another failure, which has a reference', async () => {
    const api = standInApi()
    api.refuses('post', VERIFY, 'internal_error', 500)
    checking()
    await pass(60)

    const alert = screen.getByRole('alert')
    expect(title()).toBe('We could not check your payment')
    expect(alert.textContent).toContain('Something went wrong on our side.')
    expect(alert.textContent).toContain('request-1')
    expect(screen.getByRole('link', { name: 'See your order' })).toBeDefined()
    expect(posts(api)).toBe(1)
    api.answers('post', VERIFY, { state: 'PAID' })

    act(() => screen.getByRole('button', { name: 'Check again' }).click())
    await pass(0)

    expect(openAnew).toHaveBeenCalledOnce()
  })

  it('is not asked for any more once the shopper left the page', async () => {
    const api = standInApi()
    api.answers('post', VERIFY, { state: 'WAITING' })
    checking()
    await pass(1)

    cleanup()
    await pass(60)

    expect(posts(api)).toBe(1)
  })
})
