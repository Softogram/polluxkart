// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { Coupon } from '@/lib/coupons'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import CouponsPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/coupons',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const COUPONS = '/api/v1/admin/promotions/coupons'

const coupon = (id: string, code: string, more: Partial<Coupon> = {}): Coupon => ({
  id,
  version: 0,
  code,
  kind: 'PERCENT',
  percent: 10,
  amountPaise: null,
  minimumOrderPaise: null,
  maximumDiscountPaise: 50000,
  startsOn: '2026-12-01',
  endsOn: '2026-12-31',
  totalLimit: 100,
  perShopperLimit: 1,
  uses: 3,
  status: 'ACTIVE',
  standing: 'RUNNING',
  createdAt: '2026-11-30T10:00:00Z',
  ...more,
})

it('lists the coupons as the API sends them, with their terms, days, uses and where they stand', async () => {
  standInApi().answers('get', COUPONS, {
    items: [
      coupon('1', 'DIWALI10'),
      coupon('2', 'FLAT500', {
        kind: 'FIXED',
        percent: null,
        amountPaise: 50000,
        maximumDiscountPaise: null,
        minimumOrderPaise: 200000,
        endsOn: null,
        totalLimit: null,
        uses: 1,
        status: 'PAUSED',
        standing: 'PAUSED',
      }),
      coupon('3', 'LAST5', { uses: 100, standing: 'USED_UP' }),
    ],
  })

  render(await CouponsPage())

  const main = within(screen.getByRole('main'))
  const rows = within(main.getByRole('list')).getAllByRole('listitem')
  expect(rows.map(({ textContent }) => textContent)).toEqual([
    'DIWALI10Running10% off the goods, at most ₹500.' +
      'From 1 December 2026 to 31 December 2026. 3 of 100 orders used it.',
    'FLAT500Paused₹500 off the goods, for goods of ₹2,000 or more.' +
      'From 1 December 2026, with no end. 1 order used it, with no limit.',
    'LAST5Used up10% off the goods, at most ₹500.' +
      'From 1 December 2026 to 31 December 2026. 100 of 100 orders used it.',
  ])
  expect(within(rows[1]!).getByRole('link').getAttribute('href')).toBe('/admin/coupons/2')
  expect(screen.getByRole('link', { name: 'Add a coupon' }).getAttribute('href')).toBe(
    '/admin/coupons/new',
  )
})

it('leads to adding the first coupon when there is none', async () => {
  standInApi().answers('get', COUPONS, { items: [] })

  render(await CouponsPage())

  expect(screen.getByText('No coupon yet')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Add a coupon' }).getAttribute('href')).toBe(
    '/admin/coupons/new',
  )
  expect(within(screen.getByRole('main')).queryByRole('list')).toBeNull()
})

it('says so when the list cannot be read', async () => {
  standInApi().refuses('get', COUPONS, 'service_unavailable', 503)

  render(await CouponsPage())

  expect(
    screen.getByText(`${SHOP_NAME} is not available for a moment. Please try again soon.`),
  ).toBeTruthy()
})
