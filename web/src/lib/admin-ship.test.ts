import { expect, it } from 'vitest'
import { offered } from './admin-ship'

// W2 of docs/design/test/issue-149-pack-and-ship.md
it('offers for a new parcel only the couriers that the shop offers, in the order of the list', () => {
  expect(
    offered([
      { id: 'town', name: 'Town Post', status: 'OFFERED' },
      { id: 'old', name: 'Old Post', status: 'HIDDEN' },
      { id: 'swift', name: 'Swift Couriers', status: 'OFFERED' },
    ]).map(({ name }) => name),
  ).toEqual(['Town Post', 'Swift Couriers'])
  expect(offered([{ id: 'old', name: 'Old Post', status: 'HIDDEN' }])).toEqual([])
})
