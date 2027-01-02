// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { STATUSES, type OrderStatus } from '@/lib/orders'
import { ParcelOf, StatusBadge } from './OrderParts'

afterEach(cleanup)

/** The colour of a badge, by the class that its kind gives it. */
function colourOf(status: OrderStatus): string {
  render(<StatusBadge status={status} />)
  const badge = screen.getByText(STATUSES[status].word)
  const name = badge.className
  cleanup()
  if (name.includes('bg-warning')) return 'warning'
  if (name.includes('bg-secondary')) return 'secondary'
  if (name.includes('before:bg-success')) return 'success'
  if (name.includes('bg-primary')) return 'primary'
  return name.includes('bg-') ? 'another' : 'outline'
}

// T1, and the readable pairs of #48
it('gives each status its word and a readable colour, as the design says', () => {
  const statuses = Object.keys(STATUSES) as OrderStatus[]

  expect(Object.fromEntries(statuses.map((status) => [status, colourOf(status)]))).toEqual({
    PENDING_PAYMENT: 'warning',
    CONFIRMED: 'secondary',
    PACKED: 'secondary',
    SHIPPED: 'secondary',
    DELIVERED: 'success',
    RTO: 'outline',
    RETURN_REQUESTED: 'outline',
    RETURNED: 'outline',
    // W8 of docs/design/test/issue-403-replacement.md: as readable as the parcel still to come.
    REPLACEMENT_DUE: 'secondary',
    // W8 of docs/design/test/issue-435-ship-replacement.md: on its way, and then arrived.
    REPLACEMENT_SHIPPED: 'secondary',
    REPLACED: 'success',
    CANCELLED: 'outline',
  })
})

// W5 of docs/design/test/issue-431-e-way-bills.md
it("shows an e-way bill only where the page gives one, which the shopper's page never does", () => {
  const parcel = {
    courier: 'Swift Couriers',
    trackingNumber: 'AWB 123',
    trackingLink: null,
    shippedAt: '2026-12-22T13:15:00Z',
  }
  const { unmount } = render(<ParcelOf parcel={parcel} status="SHIPPED" />)
  expect(screen.getByRole('region', { name: 'The parcel' }).textContent).not.toContain('E-way')
  unmount()

  render(<ParcelOf parcel={parcel} status="SHIPPED" ewayBill="431000000001" />)
  expect(screen.getByText('E-way bill 4310 0000 0001')).toBeTruthy()
})

// W1 of docs/design/test/issue-453-correct-tracking-number.md
it("puts the admin's own buttons below the link, which the shopper's page never gives", () => {
  const parcel = {
    courier: 'Swift Couriers',
    trackingNumber: 'AWB 123',
    trackingLink: 'https://courier.example/track/AWB%20123',
    shippedAt: '2026-12-22T13:15:00Z',
  }
  const { unmount } = render(<ParcelOf parcel={parcel} status="SHIPPED" />)
  expect(screen.queryByRole('button')).toBeNull()
  unmount()

  render(
    <ParcelOf parcel={parcel} status="SHIPPED" follow="Follow the parcel">
      <button type="button">Correct the tracking number</button>
    </ParcelOf>,
  )
  const box = screen.getByRole('region', { name: 'The parcel' })
  expect(box.lastElementChild?.textContent).toBe('Correct the tracking number')
  expect(
    screen
      .getByRole('link', { name: 'Follow the parcel (opens in a new tab)' })
      .compareDocumentPosition(screen.getByRole('button')) & Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy()
})
