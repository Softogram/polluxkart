// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { StockLine } from '@/lib/stock'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { AdjustForm, ReceiveForm, WhatHappened } from './StockForms'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const RECEIPTS = '/api/v1/admin/inventory/stock/{sku}/receipts'
const ADJUSTMENTS = '/api/v1/admin/inventory/stock/{sku}/adjustments'
const WHAT = 'Galaxy A56 (Black, code A56-BLACK)'

function written(onHandAfter: number): { movement: StockLine } {
  return {
    movement: {
      id: 'm1',
      at: '2026-12-21T05:00:00Z',
      reason: 'RECEIPT',
      cause: null,
      changeOnHand: 1,
      changeReserved: 0,
      onHandAfter,
      reservedAfter: 0,
      admin: 'a1',
      order: null,
      note: null,
    },
  }
}

async function fill(label: string, text: string) {
  const field = screen.getByLabelText(label)
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const posts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('POST'))
/** Its words say how many, once they are a number that it takes. */
const receive = () => userEvent.click(screen.getByRole('button', { name: /^Add / }))

it('records what arrived, with a note, and says how many there are now', async () => {
  const api = standInApi()
  api.answers('post', RECEIPTS, written(25))
  render(<ReceiveForm sku="s1" onHand={6} />)

  await fill('How many arrived', ' 10 ')
  await fill('Note (optional)', 'Bill 42 from Acme')
  await receive()

  expect(
    (await screen.findByText('10 units received. 25 in the shop now.')).getAttribute('role'),
  ).toBe('status')
  expect(posts(api.calls)).toEqual(['POST /api/v1/admin/inventory/stock/s1/receipts'])
  expect(api.sent).toEqual([{ quantity: 10, note: 'Bill 42 from Acme' }])
  expect(refresh).toHaveBeenCalledOnce()
  expect(screen.getByLabelText<HTMLInputElement>('How many arrived').value).toBe('')
  expect(screen.getByLabelText<HTMLInputElement>('Note (optional)').value).toBe('')
})

it('says on its button how many it adds, and beside it what the shop has then', async () => {
  standInApi()
  render(<ReceiveForm sku="s1" onHand={6} />)
  const button = () => screen.getByRole('button', { name: /^Add / }).textContent

  expect(button()).toBe('Add the units')
  await fill('How many arrived', '10')
  expect(button()).toBe('Add 10 units')
  expect(screen.getByText('6 in the shop become 16.')).toBeTruthy()
  await fill('How many arrived', '1')
  expect(button()).toBe('Add 1 unit')
  await fill('How many arrived', '2.5')
  expect(button()).toBe('Add the units')
  expect(screen.queryByText(/in the shop become/)).toBeNull()
})

it('asks what happened, and shows only the form that fits', async () => {
  standInApi()
  render(<WhatHappened sku="s1" what={WHAT} onHand={6} />)
  const choice = (name: RegExp) => screen.getByRole('button', { name })

  expect(screen.getByRole('heading', { name: 'What happened?' })).toBeTruthy()
  expect(choice(/^New units arrived/).getAttribute('aria-pressed')).toBe('false')
  expect(choice(/^The number is wrong/).getAttribute('aria-pressed')).toBe('false')
  expect(screen.queryByRole('textbox')).toBeNull()

  await userEvent.click(choice(/^New units arrived/))
  expect(choice(/^New units arrived/).getAttribute('aria-pressed')).toBe('true')
  expect(screen.getByLabelText('How many arrived')).toBeTruthy()
  expect(screen.getByRole('region', { name: 'New units arrived' })).toBeTruthy()
  expect(screen.queryByLabelText('Why')).toBeNull()

  await userEvent.click(choice(/^The number is wrong/))
  expect(choice(/^New units arrived/).getAttribute('aria-pressed')).toBe('false')
  expect(screen.getByLabelText('Why')).toBeTruthy()
  expect(screen.queryByLabelText('How many arrived')).toBeNull()
  expect(screen.getByRole('region', { name: 'The number is wrong' })).toBeTruthy()
})

it('sends a change again with the same key, and the next change with a new one', async () => {
  const api = standInApi()
  api.refuses('post', RECEIPTS, 'service_unavailable', 503)
  render(<ReceiveForm sku="s1" onHand={6} />)

  await fill('How many arrived', '10')
  await receive()
  expect((await screen.findByRole('alert')).textContent).toContain('not available for a moment')
  api.answers('post', RECEIPTS, written(10))
  await receive()
  await screen.findByText('10 units received. 10 in the shop now.')
  await fill('How many arrived', '1')
  await receive()
  await screen.findByText('1 unit received. 10 in the shop now.')

  const [first, again, next] = api.keys
  expect(first).toMatch(/^[0-9a-f-]{36}$/)
  expect(again).toBe(first)
  expect(next).toMatch(/^[0-9a-f-]{36}$/)
  expect(next).not.toBe(first)
  expect(screen.queryByRole('alert')).toBeNull()
})

it.each([
  ['', 'Please fill this in.'],
  ['0', 'This does not look right. Please check it.'],
  ['10001', 'This does not look right. Please check it.'],
  ['-2', 'This does not look right. Please check it.'],
  ['2.5', 'This does not look right. Please check it.'],
])('refuses %j before sending anything', async (typed, mistake) => {
  const api = standInApi()
  render(<ReceiveForm sku="s1" onHand={6} />)

  await fill('How many arrived', typed)
  await receive()

  expect(await screen.findByText(mistake)).toBeTruthy()
  expect(posts(api.calls)).toEqual([])
})

it('takes 10,000 at once', async () => {
  const api = standInApi()
  api.answers('post', RECEIPTS, written(10_000))
  render(<ReceiveForm sku="s1" onHand={6} />)

  await fill('How many arrived', '10000')
  await receive()

  await vi.waitFor(() => expect(api.sent).toEqual([{ quantity: 10_000, note: null }]))
})

it('asks before taking units away, and names the product, the version and the number', async () => {
  const api = standInApi()
  api.answers('post', ADJUSTMENTS, written(8))
  render(<AdjustForm sku="s1" what={WHAT} onHand={10} />)

  await fill('How many are gone', '2')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'Damaged')
  await press('Take them away')

  const question = screen.getByRole('alertdialog', { name: 'Take 2 units away?' })
  expect(question.textContent).toContain(
    '2 units of Galaxy A56 (Black, code A56-BLACK) leave the stock as damaged. 10 in the shop become 8.',
  )
  expect(posts(api.calls)).toEqual([])
  await userEvent.click(within(question).getByRole('button', { name: 'Take them away' }))

  expect(
    (await screen.findByText('2 units taken away. 8 in the shop now.')).getAttribute('role'),
  ).toBe('status')
  expect(api.sent).toEqual([{ change: -2, cause: 'DAMAGED', note: null }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends nothing when the admin goes back', async () => {
  const api = standInApi()
  render(<AdjustForm sku="s1" what={WHAT} onHand={10} />)

  await fill('How many are gone', '2')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'Lost')
  await press('Take them away')
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Go back' }),
  )

  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(posts(api.calls)).toEqual([])
  expect(screen.getByLabelText<HTMLInputElement>('How many are gone').value).toBe('2')
})

it('adds units without a question, and offers neither damage nor loss for them', async () => {
  const api = standInApi()
  api.answers('post', ADJUSTMENTS, written(11))
  render(<AdjustForm sku="s1" what={WHAT} onHand={10} />)

  await userEvent.click(screen.getByLabelText('More units are there than the number says'))
  const reasons = within(screen.getByLabelText('Why')).getAllByRole('option')
  expect(reasons.map((option) => option.textContent)).toEqual([
    'Please choose',
    'Counting correction',
    'Other, said in the note',
  ])
  await fill('How many more', '1')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'Counting correction')
  await fill('Note', 'One stood behind the shelf')
  await press('Add them')

  expect((await screen.findByText('1 unit added. 11 in the shop now.')).getAttribute('role')).toBe(
    'status',
  )
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(api.sent).toEqual([
    { change: 1, cause: 'COUNT_CORRECTION', note: 'One stood behind the shelf' },
  ])
})

it('needs a reason before it asks anything', async () => {
  const api = standInApi()
  render(<AdjustForm sku="s1" what={WHAT} onHand={10} />)

  await fill('How many are gone', '2')
  await press('Take them away')

  expect(await screen.findByText('Please fill this in.')).toBeTruthy()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(posts(api.calls)).toEqual([])
})

it('says why the shop refused, and keeps what was typed', async () => {
  const api = standInApi()
  api.refuses('post', ADJUSTMENTS, 'stock_too_low', 409)
  render(<AdjustForm sku="s1" what={WHAT} onHand={3} />)

  await fill('How many are gone', '5')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'Lost')
  await press('Take them away')
  // No number below zero, not even in a question.
  expect(screen.getByRole('alertdialog').textContent).not.toContain('become')
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Take them away' }),
  )

  expect((await screen.findByRole('alert')).textContent).toContain(
    'There are not that many units in the shop that are free.',
  )
  expect(screen.getByLabelText<HTMLInputElement>('How many are gone').value).toBe('5')
  expect(refresh).not.toHaveBeenCalled()
})

it('puts a missing note where the note goes', async () => {
  const api = standInApi()
  api.refuses('post', ADJUSTMENTS, 'note_needed', 400)
  render(<AdjustForm sku="s1" what={WHAT} onHand={10} />)

  await userEvent.click(screen.getByLabelText('More units are there than the number says'))
  await fill('How many more', '1')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'Other, said in the note')
  await press('Add them')

  expect(await screen.findByText('Please say in the note what happened.')).toBeTruthy()
  expect(document.activeElement).toBe(screen.getByLabelText('Note'))
  expect(api.keys).toHaveLength(1)
})

it('forgets the news of the last change when the next one fails', async () => {
  const api = standInApi()
  api.answers('post', RECEIPTS, written(10))
  render(<ReceiveForm sku="s1" onHand={6} />)

  await fill('How many arrived', '10')
  await receive()
  await screen.findByText('10 units received. 10 in the shop now.')
  api.refuses('post', RECEIPTS, 'service_unavailable', 503)
  await fill('How many arrived', '5')
  await receive()

  await screen.findByRole('alert')
  expect(screen.getByRole('status').textContent).toBe('')
})

it('is ready to take units away again after adding, with a new key', async () => {
  const api = standInApi()
  api.answers('post', ADJUSTMENTS, written(11))
  render(<AdjustForm sku="s1" what={WHAT} onHand={10} />)

  await userEvent.click(screen.getByLabelText('More units are there than the number says'))
  await fill('How many more', '1')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'Counting correction')
  await press('Add them')
  await screen.findByText('1 unit added. 11 in the shop now.')

  expect(
    screen.getByLabelText<HTMLInputElement>(
      'Units are gone, or fewer are there than the number says',
    ).checked,
  ).toBe(true)
  await fill('How many are gone', '1')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'Lost')
  await press('Take them away')
  await userEvent.click(
    within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Take them away' }),
  )
  await screen.findByText('1 unit taken away. 11 in the shop now.')

  const [first, second] = api.keys
  expect(first).toMatch(/^[0-9a-f-]{36}$/)
  expect(second).toMatch(/^[0-9a-f-]{36}$/)
  expect(second).not.toBe(first)
})
