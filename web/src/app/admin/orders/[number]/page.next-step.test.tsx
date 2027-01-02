// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import type { AdminOrder } from '../words'
import OrderPage from './page'
import { nextStepOf } from './steps'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/orders/PK2612-00042',
  useRouter: () => ({ refresh }),
}))

afterEach(cleanup)

const ORDER = '/api/v1/admin/orders/{number}'
const NAMES = '/api/v1/admin/users/names'
const COURIERS = '/api/v1/admin/shipping/couriers'

/** Paid online and confirmed: to be packed. */
const CONFIRMED = {
  number: 'PK2612-00042',
  placedAt: '2026-12-30T05:12:00Z',
  status: 'CONFIRMED',
  paymentMethod: 'ONLINE',
  paymentStatus: 'CAPTURED',
  shopperId: 'priya',
  lines: [
    {
      name: 'Galaxy A56',
      brand: 'Samsung',
      choices: 'Black',
      picture: null,
      quantity: 1,
      unitPricePaise: 6_448_900,
      amountPaise: 6_448_900,
    },
  ],
  units: 1,
  goodsPaise: 6_448_900,
  couponCode: null,
  discountPaise: 0,
  deliveryFeePaise: 0,
  cashFeePaise: 0,
  totalPaise: 6_448_900,
  supply: 'WITHIN_STATE',
  cgstPaise: 491_865,
  sgstPaise: 491_865,
  igstPaise: 0,
  deliverTo: {
    name: 'Priya Sharma',
    phone: '9876543210',
    line1: 'Flat 4B, Lotus Apartments',
    line2: null,
    landmark: null,
    city: 'Lucknow',
    state: 'UTTAR_PRADESH',
    pincode: '226010',
    district: 'Lucknow',
  },
  fewestDays: 2,
  mostDays: 4,
  history: [
    {
      from: null,
      to: 'CONFIRMED',
      by: 'SHOPPER',
      byId: 'priya',
      note: null,
      reason: null,
      at: '2026-12-30T05:12:00Z',
    },
  ],
  payments: [],
  refunds: [],
  allowedMoves: ['PACKED', 'CANCELLED'],
  refundIfCancelledPaise: 6_448_900,
  invoiceNumber: null,
  shipRequest: null,
  shipment: null,
  mayRecordCash: false,
  cashCollection: null,
  returnLastDay: null,
  returnWindowOpen: false,
  returnAsked: null,
  mayRecordPayback: false,
  // No tracking number was corrected (#453).
  trackingCorrections: [],
} satisfies AdminOrder

const PACKED = {
  ...CONFIRMED,
  status: 'PACKED',
  allowedMoves: ['SHIPPED', 'CANCELLED'],
} satisfies AdminOrder

const show = async () =>
  OrderPage({
    params: Promise.resolve({ number: 'PK2612-00042' }),
    searchParams: Promise.resolve({}),
  })

function shopWith(order: AdminOrder) {
  const api = standInApi()
  api.answers('get', ORDER, order)
  api.answers('get', NAMES, { items: [{ id: 'priya', name: 'Priya Sharma' }] })
  api.answers('get', COURIERS, {
    items: [
      { id: 'swift', name: 'Swift Couriers', status: 'OFFERED', version: 0, trackingPage: null },
    ],
  })
  return api
}

const part = (name: string) => within(screen.getByRole('region', { name }))

// N5 of docs/design/test/issue-424-admin-orders-look.md
it('says where you are, the status, when it was placed, the way to pay and the total', async () => {
  shopWith(CONFIRMED)

  render(await show())

  const crumbs = within(screen.getByRole('navigation', { name: 'Where you are' }))
  expect(crumbs.getByRole('link', { name: 'Orders' }).getAttribute('href')).toBe('/admin/orders')
  expect(crumbs.getByText('Order PK2612-00042').getAttribute('aria-current')).toBe('page')
  const title = screen.getByRole('heading', { level: 1 })
  expect(title.textContent).toBe('Order PK2612-00042')
  expect(title.parentElement!.textContent).toBe('Order PK2612-00042Confirmed')
  expect(screen.getByText('Placed 30 December 2026 at 10:42 am · Online · ₹64,489')).toBeTruthy()
})

// N3
it('draws the way of the order, which a screen reader hears with where each step stands', async () => {
  shopWith(CONFIRMED)

  render(await show())

  const steps = part('Where the order stands').getAllByRole('listitem')
  expect(steps.map((step) => step.textContent)).toEqual([
    'Placed, done',
    'Paid, done',
    'Packed, next',
    'Shipped',
    'Delivered',
  ])
  expect(steps[0]!.querySelector('[aria-hidden]')!.className).toContain('bg-primary-dark')
  expect(steps[2]!.querySelector('[aria-hidden]')!.className).toMatch(/ bg-primary$/)
  expect(steps[3]!.querySelector('[aria-hidden]')!.className).toContain('bg-muted')
})

// N3
it('lets each word of the way stand under its own bar, on a phone with the tick above it', async () => {
  shopWith(CONFIRMED)

  render(await show())

  const steps = part('Where the order stands').getAllByRole('listitem')
  // A bar of the list is at least as wide as its word, which a grid of five equal columns does not keep.
  expect(steps[0]!.parentElement!.className).toContain('flex ')
  expect(steps[0]!.parentElement!.className).not.toContain('grid')
  for (const step of steps) {
    expect(step.className).toContain('flex-1')
    const words = step.lastElementChild!
    expect(words.className).toContain('flex-col')
    expect(words.className).toContain('sm:flex-row')
    // A step without its tick keeps the tick's room on a phone, so that the five words stand in one line.
    expect(words.firstElementChild!.getAttribute('class')).toContain('size-4')
  }
})

// N1 and N4
it('puts the next step first, in its box, and the cancel last with what becomes of the money', async () => {
  shopWith(CONFIRMED)

  render(await show())

  const next = part('Next step')
  expect(next.getByText('Pack it').className).toContain('text-2xl')
  expect(
    next.getByText(
      'Pack what was ordered, then mark it as packed. The shopper can no longer cancel it then.',
    ),
  ).toBeTruthy()
  expect(next.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Mark as packed',
  ])
  expect(screen.getByRole('region', { name: 'Next step' }).className).toContain(
    'border-2 border-primary-dark',
  )
  expect(screen.queryByRole('region', { name: 'Other steps' })).toBeNull()
  expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
    'Mark as packed',
    'Cancel this order',
  ])
})

// N6
it('keeps what a step said in sight once the page loads the order again, and names the step after it', async () => {
  const api = shopWith(CONFIRMED)
  api.answers('post', '/api/v1/admin/orders/{number}/packing', {
    number: 'PK2612-00042',
    packedAt: '2026-12-30T06:00:00Z',
  })
  const { rerender } = render(await show())

  await userEvent.click(screen.getByRole('button', { name: 'Mark as packed' }))
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Mark as packed' }),
  )
  expect(await screen.findByText('The order is packed.')).toBeTruthy()
  expect(refresh).toHaveBeenCalled()

  // The page loads the order again, as router.refresh() does: the same parts in the same places, with new answers.
  api.answers('get', ORDER, PACKED)
  rerender(await show())

  const next = part('Next step')
  expect(next.getByText('Give it to the courier, and ship it')).toBeTruthy()
  expect(next.getByText('The order is packed.')).toBeTruthy()
  expect(next.getByRole('button', { name: 'Ship this order' })).toBeTruthy()
  expect(part('Where the order stands').getAllByRole('listitem')[2]!.textContent).toBe(
    'Packed, done',
  )
})

// N7
it('has no box when no step moves the order on, and no bars for a cancelled order', async () => {
  shopWith({ ...CONFIRMED, status: 'CANCELLED', paymentStatus: 'REFUNDED', allowedMoves: [] })

  render(await show())

  expect(screen.queryByRole('region', { name: 'Next step' })).toBeNull()
  expect(screen.queryByRole('region', { name: 'Where the order stands' })).toBeNull()
  expect(screen.queryByRole('region', { name: 'If it must stop' })).toBeNull()
  expect(screen.queryAllByRole('button')).toEqual([])
})

// W9 of docs/design/test/issue-454-packing-slip.md
it.each([
  ['to pack', CONFIRMED],
  ['to ship', PACKED],
])('links to the packing slip in the box of the next step, for an order %s', async (_, order) => {
  shopWith(order)

  render(await show())

  const link = part('Next step').getByRole('link', { name: 'Print the packing slip' })
  expect(link.getAttribute('href')).toBe('/admin/orders/PK2612-00042/packing-slip')
  expect(link.querySelector('svg')!.getAttribute('aria-hidden')).toBe('true')
  // Under the sentence of the step, above its button.
  expect(link.previousElementSibling!.textContent).toBe(nextStepOf(order)!.what)
  expect(screen.getAllByRole('link', { name: 'Print the packing slip' })).toHaveLength(1)
})

// W9
it('has no link to the packing slip once no parcel is made up', async () => {
  shopWith({ ...CONFIRMED, status: 'CANCELLED', paymentStatus: 'REFUNDED', allowedMoves: [] })

  render(await show())

  expect(screen.queryByRole('link', { name: 'Print the packing slip' })).toBeNull()
})
