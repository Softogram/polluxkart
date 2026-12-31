// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { SpecField } from '@/lib/category'
import '@/test/dialog'
import { BATTERY, BLACK, DRAFT, shopWith } from '@/test/catalog'
import VersionsPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/products/p1/versions',
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}))

afterEach(cleanup)

const COLOUR: SpecField = {
  ...BATTERY,
  id: 'f9',
  key: 'colour',
  kind: 'CHOICE',
  label: 'Colour',
  unit: null,
  choices: ['Black', 'Blue'],
  variant: true,
}

async function show() {
  render(
    await VersionsPage({
      params: Promise.resolve({ id: 'p1' }),
      searchParams: Promise.resolve({}),
    }),
  )
}

it('is step 2 of a draft: its versions with their stock, the form for the next, and the way on', async () => {
  shopWith(
    {
      ...DRAFT,
      skus: [
        { ...BLACK, options: { f9: 'Black' } },
        { ...BLACK, id: 's2', code: 'A56-BLU', active: false, options: { f9: 'Blue' } },
      ],
    },
    { fields: [BATTERY, COLOUR], onHand: 5, reserved: 3 },
  )

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Galaxy A56')
  expect(screen.getByText('Step 2 of 5: Versions and prices')).toBeTruthy()
  const table = within(screen.getByRole('table', { name: 'Versions of Galaxy A56' }))
  expect(
    table
      .getAllByRole('row')
      .slice(1)
      .map((row) => row.textContent),
  ).toEqual([
    'BlackA56-BLK₹34,999₹31,99953 heldLow2Change BlackStock of Black',
    'BlueA56-BLU Not sold₹34,999₹31,99953 heldLow2Change BlueStock of Blue',
  ])
  expect(table.getByRole('link', { name: 'Stock of Blue' }).getAttribute('href')).toBe(
    '/admin/products/p1/versions/s2/stock',
  )
  expect(screen.getByRole('heading', { name: 'Add the next version' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Go on to the pictures' }).getAttribute('href')).toBe(
    '/admin/products/p1/pictures',
  )
  expect(screen.getByRole('link', { name: 'Stop here' }).getAttribute('href')).toBe(
    '/admin/products?status=DRAFT',
  )
})

it('asks for the first version of a draft that has none', async () => {
  shopWith({ ...DRAFT, skus: [], missing: ['VERSION'] })

  await show()

  expect(screen.queryByRole('table')).toBeNull()
  expect(screen.getByText(/^None yet. A version is what a shopper buys/)).toBeTruthy()
  expect(screen.getByRole('heading', { name: 'Add the first version' })).toBeTruthy()
})

it('leads a product on sale back to its own page, with no steps', async () => {
  shopWith({ ...DRAFT, status: 'PUBLISHED', wasShown: true })

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Versions of Galaxy A56')
  expect(screen.queryByRole('navigation', { name: 'Steps' })).toBeNull()
  expect(screen.queryByRole('link', { name: 'Stop here' })).toBeNull()
  expect(screen.getByRole('link', { name: 'Galaxy A56' }).getAttribute('href')).toBe(
    '/admin/products/p1',
  )
})
