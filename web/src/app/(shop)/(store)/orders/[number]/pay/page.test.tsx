// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { SHOWN, WAITING } from '@/test/orders'
import { SCRIPT } from '@/test/payments'
import PayPage from './page'

vi.mock('next/headers', () => ({
  headers: () => Promise.resolve(new Headers({ cookie: '__Host-pk_session=abc' })),
}))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({ refresh: vi.fn() }),
  redirect: (to: string) => {
    throw new Error(`goes to ${to}`)
  },
  notFound: () => {
    throw new Error('is not found')
  },
}))
// The page's own part is tested in Pay.test.tsx.
vi.mock('./Pay', () => ({
  Pay: ({ number, script }: { number: string; script: string }) => (
    <p>
      pays {number} with {script}
    </p>
  ),
}))

afterEach(() => {
  cleanup()
  vi.unstubAllEnvs()
})

const at = (number: string) => ({
  params: Promise.resolve({ number }),
  searchParams: Promise.resolve({}),
})

/** The page as the server makes it, and drawn: PageFailed sends a visitor on only when it is drawn. */
const shown = async (number: string) => render(await PayPage(at(number)))

// W14
it("reads the shopper's order on the server, and pays it with the script of the setting", async () => {
  vi.stubEnv('RAZORPAY_CHECKOUT', SCRIPT)
  const api = standInApi()
  api.answers('get', '/api/v1/orders/{number}', WAITING)

  await shown(WAITING.number)

  expect(api.calls).toEqual([`GET /api/v1/orders/${WAITING.number}`])
  expect(screen.getByText(`pays ${WAITING.number} with ${SCRIPT}`)).toBeDefined()
})

it('is not found for an order of somebody else, as for a number that no order has', async () => {
  standInApi().refuses('get', '/api/v1/orders/{number}', 'order_not_found', 404)

  await expect(shown(WAITING.number)).rejects.toThrow('is not found')
})

it.each([
  ['a cash order', SHOWN],
  ['an order that is not pending', { ...WAITING, status: 'CANCELLED' as const }],
  ['an order paid in cash', { ...WAITING, paymentMethod: 'CASH_ON_DELIVERY' as const }],
  ['an order whose payment is in', { ...WAITING, paymentStatus: 'CAPTURED' as const }],
])('leads %s to its confirmation', async (_, order) => {
  standInApi().answers('get', '/api/v1/orders/{number}', order)

  await expect(shown(order.number)).rejects.toThrow(`goes to /orders/${order.number}/confirmation`)
})

it('sends a visitor who is not signed in to sign in, and back to this page', async () => {
  standInApi().refuses('get', '/api/v1/orders/{number}', 'unauthenticated', 401)

  await expect(shown(WAITING.number)).rejects.toThrow(
    `goes to /login?next=${encodeURIComponent(`/orders/${WAITING.number}/pay`)}`,
  )
})
