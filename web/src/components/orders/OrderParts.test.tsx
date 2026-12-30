// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { STATUSES, type OrderStatus } from '@/lib/orders'
import { StatusBadge } from './OrderParts'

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
