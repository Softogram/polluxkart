// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { Coupon } from '@/lib/coupons'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import CouponPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/coupons/c-1',
  useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }),
}))

afterEach(cleanup)

const ID = '00000000-0000-4000-8000-000000000001'
const COUPON = '/api/v1/admin/promotions/coupons/{id}'
const NEW_YEAR: Coupon = {
  id: ID,
  version: 1,
  code: 'NEWYEAR10',
  kind: 'PERCENT',
  percent: 10,
  amountPaise: null,
  minimumOrderPaise: 200000,
  maximumDiscountPaise: 50000,
  startsOn: '2027-01-01',
  endsOn: '2027-01-05',
  totalLimit: 500,
  perShopperLimit: 1,
  uses: 0,
  status: 'ACTIVE',
  standing: 'NOT_STARTED',
  createdAt: '2026-12-30T10:00:00Z',
}

const props = { params: Promise.resolve({ id: ID }) } as PageProps<'/admin/coupons/[id]'>

async function show(coupon: Coupon) {
  standInApi().answers('get', COUPON, coupon)
  render(await CouponPage(props))
}

it('asks the questions at the left, with the coupon in words, its uses and pausing it at the right', async () => {
  await show(NEW_YEAR)

  expect(screen.getByRole('navigation', { name: 'Where you are' }).textContent).toBe(
    'CouponsNEWYEAR10',
  )
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('NEWYEAR10')
  expect(screen.getByText('Not started yet')).toBeTruthy()
  expect(
    screen.getByText(
      'A change counts from the next checkout. Orders that are placed keep their discount.',
    ),
  ).toBeTruthy()
  expect(screen.getByRole('form', { name: 'Change the coupon' })).toBeTruthy()
  const words = screen.getByRole('region', { name: 'The coupon in words' })
  expect(words.className).toContain('bg-secondary')
  expect(words.querySelector('.border-dashed')?.textContent).toBe(
    'NEWYEAR1010% off the goods, at most ₹500, for goods of ₹2,000 or more.' +
      'From 1 January 2027 to 5 January 2027.',
  )
  expect(screen.getByRole('region', { name: 'Used so far' }).textContent).toBe(
    'Used so far0of 500 orders',
  )
  const stops = within(screen.getByRole('region', { name: 'When the shop stops it' }))
  expect(stops.getByText(/A coupon is never deleted\./)).toBeTruthy()
  expect(stops.getByRole('button', { name: 'Pause the coupon' })).toBeTruthy()
  expect(
    screen.getByRole('link', { name: 'Everything done to this coupon' }).getAttribute('href'),
  ).toBe(`/admin/audit?subject=${ID}`)
})

it('says that a paused coupon is paused, and counts its uses with no limit', async () => {
  await show({ ...NEW_YEAR, status: 'PAUSED', standing: 'PAUSED', totalLimit: null, uses: 1234 })

  expect(screen.getByRole('region', { name: 'Used so far' }).textContent).toBe(
    'Used so far1,234orders, with no limit',
  )
  const paused = within(screen.getByRole('region', { name: 'This coupon is paused' }))
  expect(
    paused.getByText('Checkout does not take it. Orders that used it keep their discount.'),
  ).toBeTruthy()
})

it('says what went wrong when the coupon does not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', COUPON, 'service_unavailable', 503)

  render(await CouponPage(props))

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.queryByRole('form')).toBeNull()
})
