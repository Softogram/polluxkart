import { expect, it } from 'vitest'
import { countOf, daysOf, listOf, TO_PACK_IN_CASH } from './numbers'
import { filtersIn } from '@/lib/filters'
import { KNOWN, pageWith } from './orders/words'

it.each([
  ['2026-12-23', '2026-12-23', '23 December 2026'],
  ['2026-12-17', '2026-12-23', '17 to 23 December 2026'],
  ['2026-11-28', '2026-12-04', '28 November to 4 December 2026'],
  ['2026-12-29', '2027-01-04', '29 December 2026 to 4 January 2027'],
  ['2028-02-23', '2028-02-29', '23 to 29 February 2028'],
])('writes the days from %s to %s as people read them', (from, to, words) => {
  expect(daysOf({ from, to })).toBe(words)
})

it('links each number to the list with exactly its filters', () => {
  const week = { from: '2026-12-17', to: '2026-12-23' }

  expect(listOf(week)).toBe('/admin/orders?from=2026-12-17&to=2026-12-23')
  expect(listOf(week, 'RETURN_REQUESTED')).toBe(
    '/admin/orders?from=2026-12-17&status=RETURN_REQUESTED&to=2026-12-23',
  )
  expect(TO_PACK_IN_CASH).toBe(
    '/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED',
  )
})

it.each([
  ['/admin/orders?from=2026-12-17&to=2026-12-23'],
  ['/admin/orders?from=2026-12-17&status=SHIPPED&to=2026-12-23'],
  ['/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED'],
])('writes %s as the list writes its own address, so that one list has one address', (address) => {
  const filters = filtersIn(
    Object.fromEntries(new URL(address, 'https://shop.test').searchParams),
    KNOWN,
  )
  // The list's own link to itself, as a filter in words removes and keeps the others.
  expect(pageWith(filters, 'page')).toBe(address)
})

it.each([
  [0, '0 orders'],
  [1, '1 order'],
  [2, '2 orders'],
  [100000, '1,00,000 orders'],
])('counts %i with its word and Indian digit grouping', (count, words) => {
  expect(countOf(count, 'order', 'orders')).toBe(words)
})
