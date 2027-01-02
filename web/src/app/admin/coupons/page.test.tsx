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

const SOME = [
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
  coupon('4', 'SOON20', { percent: 20, uses: 0, standing: 'NOT_STARTED' }),
]

const cellsOf = (group: HTMLElement) =>
  within(within(group).getByRole('table'))
    .getAllByRole('row')
    .slice(1)
    .map((row) =>
      within(row)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    )

it('puts the coupons that checkout takes today in a group of their own, and the others below', async () => {
  standInApi().answers('get', COUPONS, { items: SOME })

  render(await CouponsPage())

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Coupons')
  expect(screen.getByText('Codes that shoppers type at checkout.')).toBeTruthy()
  const taken = screen.getByRole('region', { name: 'Checkout takes these today' })
  expect(within(taken).getByText('One is running.')).toBeTruthy()
  expect(
    within(within(taken).getByRole('table'))
      .getAllByRole('columnheader')
      .map((head) => head.textContent),
  ).toEqual(['Code', 'What it takes off', 'Days', 'Used', 'State', 'Open'])
  expect(cellsOf(taken)).toEqual([
    [
      'DIWALI10',
      '10% off the goods, at most ₹500.',
      'From 1 December 2026 to 31 December 2026',
      '3of 100',
      'Running',
      'Open DIWALI10',
    ],
  ])
  const others = screen.getByRole('region', { name: 'Checkout does not take these' })
  expect(
    within(others).getByText(
      'They have not started, are paused, used up or over. Orders that used one keep their discount.',
    ),
  ).toBeTruthy()
  expect(cellsOf(others)).toEqual([
    [
      'FLAT500',
      '₹500 off the goods, for goods of ₹2,000 or more.',
      'From 1 December 2026, with no end',
      '1no limit',
      'Paused',
      'Open FLAT500',
    ],
    [
      'LAST5',
      '10% off the goods, at most ₹500.',
      'From 1 December 2026 to 31 December 2026',
      '100of 100',
      'Used up',
      'Open LAST5',
    ],
    [
      'SOON20',
      '20% off the goods, at most ₹500.',
      'From 1 December 2026 to 31 December 2026',
      '0of 100',
      'Not started yet',
      'Open SOON20',
    ],
  ])
  expect(
    within(others).getAllByRole('link', { name: 'Open FLAT500' })[0]!.getAttribute('href'),
  ).toBe('/admin/coupons/2')
  expect(screen.getByRole('link', { name: 'Add a coupon' }).getAttribute('href')).toBe(
    '/admin/coupons/new',
  )
})

it('shows the same groups as cards on a phone', async () => {
  standInApi().answers('get', COUPONS, { items: SOME.slice(0, 2) })

  render(await CouponsPage())

  const cards = (name: string) =>
    within(screen.getByRole('list', { name }))
      .getAllByRole('listitem')
      .map((card) => card.textContent)
  expect(cards('Checkout takes these today')).toEqual([
    'DIWALI10Running10% off the goods, at most ₹500.' +
      'From 1 December 2026 to 31 December 2026. 3 of 100 orders used it.Open DIWALI10',
  ])
  expect(cards('Checkout does not take these')).toEqual([
    'FLAT500Paused₹500 off the goods, for goods of ₹2,000 or more.' +
      'From 1 December 2026, with no end. 1 order used it, with no limit.Open FLAT500',
  ])
})

it('says that none is running, and shows no second group when every coupon runs', async () => {
  standInApi().answers('get', COUPONS, { items: [SOME[1]!] })
  render(await CouponsPage())
  expect(
    within(screen.getByRole('region', { name: 'Checkout takes these today' })).getByText(
      'None is running, so checkout takes no code today.',
    ),
  ).toBeTruthy()
  cleanup()

  standInApi().answers('get', COUPONS, { items: [SOME[0]!, coupon('5', 'MORE5')] })
  render(await CouponsPage())
  expect(screen.getByText('2 are running.')).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'Checkout does not take these' })).toBeNull()
})

it('leads to adding the first coupon when there is none', async () => {
  standInApi().answers('get', COUPONS, { items: [] })

  render(await CouponsPage())

  expect(screen.getByText('No coupon yet')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Add a coupon' }).getAttribute('href')).toBe(
    '/admin/coupons/new',
  )
  expect(screen.queryByRole('table')).toBeNull()
  expect(screen.getAllByRole('link', { name: 'Add a coupon' })).toHaveLength(1)
})

it('says so when the list cannot be read', async () => {
  standInApi().refuses('get', COUPONS, 'service_unavailable', 503)

  render(await CouponsPage())

  expect(
    screen.getByText(`${SHOP_NAME} is not available for a moment. Please try again soon.`),
  ).toBeTruthy()
})
