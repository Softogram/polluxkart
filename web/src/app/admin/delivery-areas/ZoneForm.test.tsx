// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Zone } from '@/lib/delivery'
import { standInApi } from '@/test/api'
import { ZoneForm } from './ZoneForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const GOA = '/api/v1/admin/inventory/delivery-zones/{state}'
const NOT_DECIDED: Zone = {
  state: 'GOA',
  rule: 'NOT_DECIDED',
  fewestDays: null,
  mostDays: null,
  pincodes: 2,
  version: 7,
}

const choose = (name: string) => userEvent.click(screen.getByRole('radio', { name }))
const days = (label: 'Fewest days' | 'Most days') => screen.getByLabelText<HTMLInputElement>(label)
async function type(label: 'Fewest days' | 'Most days', text: string) {
  await userEvent.clear(days(label))
  if (text) await userEvent.type(days(label), text)
}
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save' }))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))

it('asks whether the shop delivers there, with three choices, and the days only for yes', () => {
  render(<ZoneForm zone={NOT_DECIDED} />)

  expect(screen.getByRole('group', { name: 'Do we deliver to Goa?' })).toBeTruthy()
  expect(screen.getAllByRole('radio').map((radio) => radio.parentElement!.textContent)).toEqual([
    'Yes, in a number of days',
    'No, not yet',
    'Not decided yet',
  ])
  expect(screen.getByRole<HTMLInputElement>('radio', { name: 'Not decided yet' }).checked).toBe(
    true,
  )
  expect(days('Fewest days').disabled).toBe(true)
  expect(days('Most days').disabled).toBe(true)
  expect(screen.getByText(/From the order to the shopper's door, from 1 to 30/)).toBeTruthy()
})

it('gives the state days, with the version that it showed, and says what shoppers read now', async () => {
  const api = standInApi()
  api.answers('put', GOA, undefined)
  render(<ZoneForm zone={NOT_DECIDED} />)

  await choose('Yes, in a number of days')
  await type('Fewest days', '2')
  await type('Most days', ' 4 ')
  await save()

  const news = await screen.findByText(
    'Saved. Shoppers in Goa now read that delivery takes 2 to 4 days.',
  )
  expect(news.getAttribute('role')).toBe('status')
  expect(puts(api.calls)).toEqual(['PUT /api/v1/admin/inventory/delivery-zones/GOA?version=7'])
  expect(api.sent).toEqual([{ rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 }])
  expect(refresh).toHaveBeenCalledOnce()
})

it.each([
  [
    'No, not yet',
    'NOT_DELIVERED',
    'Saved. Shoppers in Goa now read that we do not deliver there yet.',
  ],
  [
    'Not decided yet',
    'NOT_DECIDED',
    'Saved. Shoppers in Goa now read that we cannot say yet how long delivery takes.',
  ],
] as const)(
  'sends "%s" without days, even when days stood there',
  async (choice, rule, sentence) => {
    const api = standInApi()
    api.answers('put', GOA, undefined)
    render(<ZoneForm zone={{ ...NOT_DECIDED, rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 }} />)

    await choose(choice)
    await save()

    expect(await screen.findByText(sentence)).toBeTruthy()
    expect(api.sent).toEqual([{ rule }])
    expect(days('Fewest days').value).toBe('2')
  },
)

it.each([
  ['1', '1', 'Saved. Shoppers in Goa now read that delivery takes 1 day.'],
  ['30', '30', 'Saved. Shoppers in Goa now read that delivery takes 30 days.'],
  ['1', '30', 'Saved. Shoppers in Goa now read that delivery takes 1 to 30 days.'],
])('takes %s to %s days, the edges of what it takes', async (fewest, most, sentence) => {
  const api = standInApi()
  api.answers('put', GOA, undefined)
  render(<ZoneForm zone={NOT_DECIDED} />)

  await choose('Yes, in a number of days')
  await type('Fewest days', fewest)
  await type('Most days', most)
  await save()

  expect(await screen.findByText(sentence)).toBeTruthy()
})

it.each([
  ['', '4', 'Fewest days'],
  ['2', '', 'Most days'],
  ['0', '4', 'Fewest days'],
  ['2', '31', 'Most days'],
  ['2.5', '4', 'Fewest days'],
  ['two', '4', 'Fewest days'],
  ['-1', '4', 'Fewest days'],
] as const)('refuses %s to %s days before it asks the shop', async (fewest, most, wrong) => {
  const api = standInApi()
  render(<ZoneForm zone={NOT_DECIDED} />)

  await choose('Yes, in a number of days')
  await type('Fewest days', fewest)
  await type('Most days', most)
  await save()

  expect(days(wrong).getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(days(wrong))
  expect(puts(api.calls)).toEqual([])
})

it('refuses the fewest days above the most, in the words of the shop', async () => {
  const api = standInApi()
  render(<ZoneForm zone={NOT_DECIDED} />)

  await choose('Yes, in a number of days')
  await type('Fewest days', '5')
  await type('Most days', '4')
  await save()

  expect(
    screen.getByText(
      'Days are whole numbers from one to thirty, and the first is not more than the second.',
    ),
  ).toBeTruthy()
  expect(days('Most days').getAttribute('aria-invalid')).toBe('true')
  expect(puts(api.calls)).toEqual([])
})

it('shows the refusal of the shop under the days', async () => {
  const api = standInApi()
  api.refuses('put', GOA, 'days_do_not_fit', 400)
  render(<ZoneForm zone={NOT_DECIDED} />)

  await choose('Yes, in a number of days')
  await type('Fewest days', '2')
  await type('Most days', '4')
  await save()

  expect(await screen.findByText(/Days are whole numbers from one to thirty/)).toBeTruthy()
  expect(refresh).not.toHaveBeenCalled()
})

it('keeps what was typed when another admin was faster, and says so', async () => {
  const api = standInApi()
  api.refuses('put', GOA, 'concurrent_update', 409)
  render(<ZoneForm zone={NOT_DECIDED} />)

  await choose('Yes, in a number of days')
  await type('Fewest days', '2')
  await type('Most days', '4')
  await save()

  expect(await screen.findByText(/Somebody changed this at the same time/)).toBeTruthy()
  expect(days('Fewest days').value).toBe('2')
  expect(days('Most days').value).toBe('4')
  expect(
    screen.getByRole<HTMLInputElement>('radio', { name: 'Yes, in a number of days' }).checked,
  ).toBe(true)
  expect(refresh).not.toHaveBeenCalled()
})

it('takes away the news of a save when the next one fails', async () => {
  const api = standInApi()
  api.answers('put', GOA, undefined)
  render(<ZoneForm zone={NOT_DECIDED} />)
  await choose('No, not yet')
  await save()
  await screen.findByText(/^Saved\./)

  api.refuses('put', GOA, 'concurrent_update', 409)
  await choose('Not decided yet')
  await save()

  await screen.findByText(/Somebody changed this at the same time/)
  expect(screen.getByRole('status').textContent).toBe('')
})

it('shows what holds once the page has the new version, and keeps the news', async () => {
  const api = standInApi()
  api.answers('put', GOA, undefined)
  const { rerender } = render(<ZoneForm zone={NOT_DECIDED} />)
  await choose('No, not yet')
  await save()
  await screen.findByText(/^Saved\./)

  rerender(<ZoneForm zone={{ ...NOT_DECIDED, rule: 'NOT_DELIVERED', version: 8 }} />)

  expect(screen.getByRole<HTMLInputElement>('radio', { name: 'No, not yet' }).checked).toBe(true)
  expect(screen.getByRole('status').textContent).toMatch(/^Saved\./)
})
