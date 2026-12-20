// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import type { StockLine } from '@/lib/stock'
import { StockHistory } from './StockHistory'

afterEach(cleanup)

const RECEIPT: StockLine = {
  id: 'm1',
  at: '2026-12-21T05:00:00Z',
  reason: 'RECEIPT',
  cause: null,
  changeOnHand: 10,
  changeReserved: 0,
  onHandAfter: 10,
  reservedAfter: 0,
  admin: 'a1',
  order: null,
  note: 'Bill 42 from Acme',
}
const DAMAGED: StockLine = {
  ...RECEIPT,
  id: 'm2',
  at: '2026-12-21T06:15:00Z',
  reason: 'ADJUSTMENT',
  cause: 'DAMAGED',
  changeOnHand: -2,
  onHandAfter: 8,
  admin: 'a2',
  note: null,
}
const HELD: StockLine = {
  ...RECEIPT,
  id: 'm3',
  reason: 'RESERVE',
  changeOnHand: 0,
  changeReserved: 3,
  onHandAfter: 8,
  reservedAfter: 3,
  admin: null,
  order: 'o1',
  note: null,
}

const rows = () =>
  screen
    .getAllByRole('row')
    .slice(1)
    .map((row) =>
      within(row)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    )

it('shows each change with its time in India, who made it and the number after it', () => {
  render(
    <StockHistory lines={[HELD, DAMAGED, RECEIPT]} names={new Map([['a1', 'Ramesh Gupta']])} />,
  )

  expect(screen.getAllByRole('columnheader').map((cell) => cell.textContent)).toEqual([
    'What happened',
    'Change',
    'After',
  ])
  expect(rows()).toEqual([
    [
      'Held for an order21 December 2026 at 10:30 am, the shop, for an order',
      '+3 held',
      '8, 3 held',
    ],
    [
      'Adjusted: damaged21 December 2026 at 11:45 am, an account that no longer exists',
      '\u22122',
      '8',
    ],
    ['ReceivedBill 42 from Acme21 December 2026 at 10:30 am, Ramesh Gupta', '+10', '10'],
  ])
})

it('says that nothing happened yet', () => {
  render(<StockHistory lines={[]} names={new Map()} />)

  expect(screen.getByText('Nothing yet. The first receipt starts the history.')).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})
