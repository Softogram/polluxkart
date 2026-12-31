// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import '@/test/dialog'
import { BATTERY, BLACK, DRAFT, shopWith, withoutHistory } from '@/test/catalog'
import StockPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/products/p1/versions/s1/stock',
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}))

afterEach(cleanup)

async function show() {
  render(
    await StockPage({
      params: Promise.resolve({ id: 'p1', sku: 's1' }),
      searchParams: Promise.resolve({}),
    }),
  )
}

it('shows the three numbers of a version, with the word for them', async () => {
  withoutHistory(shopWith({ ...DRAFT, status: 'PUBLISHED' }, { onHand: 6, reserved: 4 }))

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Stock of Galaxy A56')
  expect(screen.getByText('Code A56-BLK')).toBeTruthy()
  const numbers = within(screen.getByRole('region', { name: 'The numbers' }))
  expect(numbers.getAllByRole('term').map((one) => one.textContent)).toEqual([
    'In the shop',
    'Held for orders',
    'Can be sold',
  ])
  expect(numbers.getAllByRole('definition').map((one) => one.textContent)).toEqual(['6', '4', '2'])
  // Less, and is: the signs between the numbers are for the eye alone.
  expect(
    screen
      .getByRole('region', { name: 'The numbers' })
      .querySelectorAll('dd svg[aria-hidden="true"]'),
  ).toHaveLength(2)
  // One under the other on a phone, with room at the left for the signs, so none hangs out of the box.
  expect(numbers.getAllByRole('term')[0]!.closest('dl')!.className.split(' ')).toEqual(
    expect.arrayContaining(['flex-col', 'pl-9', 'lg:flex-row', 'lg:pl-0']),
  )
  // 2 can be sold, and the shop's limit is 3.
  expect(screen.getByText('Low')).toBeTruthy()
  expect(
    screen
      .getAllByRole('link')
      .filter(({ textContent }) => textContent === 'Galaxy A56')[0]!
      .getAttribute('href'),
  ).toBe('/admin/products/p1')
})

it('names the version in the title, by its choices', async () => {
  const colour = { ...BATTERY, id: 'f2', key: 'colour', kind: 'CHOICE' as const, label: 'Colour' }
  withoutHistory(
    shopWith(
      { ...DRAFT, status: 'PUBLISHED', skus: [{ ...BLACK, options: { f2: 'Black' } }] },
      { fields: [BATTERY, { ...colour, unit: null, choices: ['Black', 'Blue'], variant: true }] },
    ),
  )

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Stock of Galaxy A56, Black')
})

it('asks what happened before it shows a form, and says what happened before', async () => {
  withoutHistory(shopWith(DRAFT))

  await show()

  expect(screen.getByRole('heading', { name: 'What happened?' })).toBeTruthy()
  expect(screen.getByRole('button', { name: /^New units arrived/ })).toBeTruthy()
  expect(screen.queryByLabelText('How many arrived')).toBeNull()
  expect(screen.getByRole('heading', { name: 'What happened before' })).toBeTruthy()
  expect(screen.getByText('Out of stock')).toBeTruthy()
})
