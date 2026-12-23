import { NextRequest } from 'next/server'
import { afterEach, expect, it, vi } from 'vitest'
import { proxy } from './proxy'

afterEach(() => vi.unstubAllEnvs())

const policyOf = (path: string) =>
  proxy(new NextRequest(`https://polluxkart.com${path}`)).headers.get('Content-Security-Policy')!

const OTHERS = [
  '/',
  '/checkout',
  '/orders/PK2612-00043/confirmation',
  '/account/orders/PK2612-00043',
]

// W12
it("lets Razorpay's script and window join the page that pays an order, and no other", () => {
  vi.stubEnv('RAZORPAY_CHECKOUT', 'https://checkout.razorpay.com/v1/checkout.js')

  const paying = policyOf('/orders/PK2612-00043/pay')

  expect(paying).toMatch(
    /script-src 'self' 'nonce-[^']+' https:\/\/checkout\.razorpay\.com https:\/\/cdn\.razorpay\.com;/,
  )
  expect(paying).toContain('frame-src https://api.razorpay.com https://checkout.razorpay.com;')
  expect(paying).toContain(
    "connect-src 'self' https://api.razorpay.com https://lumberjack.razorpay.com;",
  )
  expect(paying).toContain("img-src 'self' https://cdn.razorpay.com;")
  expect(paying).toContain("frame-ancestors 'none'")
  for (const path of [...OTHERS, '/orders/PK2612-00043/pay/more', '/orders/pay']) {
    expect(policyOf(path), path).not.toContain('razorpay')
  }
})

it('lets the stand-in on this machine serve all of it', () => {
  vi.stubEnv('RAZORPAY_CHECKOUT', 'https://localhost:8444/v1/checkout.js')

  const paying = policyOf('/orders/PK2612-00043/pay')

  expect(paying).toMatch(/script-src 'self' 'nonce-[^']+' https:\/\/localhost:8444;/)
  expect(paying).toContain('frame-src https://localhost:8444;')
  expect(paying).not.toContain('connect-src')
  for (const path of OTHERS) expect(policyOf(path), path).not.toContain('localhost:8444')
})

it('adds nothing for Razorpay without its setting', () => {
  vi.stubEnv('RAZORPAY_CHECKOUT', '')

  const paying = policyOf('/orders/PK2612-00043/pay')

  expect(paying).toMatch(/script-src 'self' 'nonce-[^']+';/)
  expect(paying).not.toContain('frame-src')
})
