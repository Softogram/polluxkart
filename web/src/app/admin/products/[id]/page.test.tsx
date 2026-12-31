// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BATTERY, BLACK, DRAFT, shopWith } from '@/test/catalog'
import '@/test/dialog'
import ProductPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/products/p1',
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
}))

afterEach(cleanup)

async function show() {
  render(
    await ProductPage({ params: Promise.resolve({ id: 'p1' }), searchParams: Promise.resolve({}) }),
  )
}

const parts = () =>
  within(screen.getByRole('region', { name: 'Is everything there?' }))
    .getAllByRole('listitem')
    .map((part) => part.textContent)

it('shows a draft that has everything as its last step, with the way onto the shelf', async () => {
  shopWith(DRAFT)

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Galaxy A56')
  expect(screen.getByText('Step 5 of 5: Check and sell')).toBeTruthy()
  expect(parts()).toEqual([
    'About it, doneSamsung, PhonesChange about it',
    'Versions and prices, done1 version, ₹31,999Change versions and prices',
    'Pictures, done1 pictureChange pictures',
    'Specifications, done1 of 1 known. Shoppers see only those.Change specifications',
  ])
  const next = within(screen.getByRole('region', { name: 'Next step' }))
  expect(next.getByRole('heading', { name: 'Put it on sale' })).toBeTruthy()
  expect(next.getByRole<HTMLButtonElement>('button', { name: 'Put it on sale' }).disabled).toBe(
    false,
  )
  expect(next.getByRole('link', { name: 'Units arrived already' }).getAttribute('href')).toBe(
    '/admin/products/p1/versions/s1/stock',
  )
  // Never shown, so it can still go.
  expect(screen.getByRole('button', { name: 'Delete the draft' })).toBeTruthy()
})

it('says what a draft still needs, and leads to the first step that has it', async () => {
  shopWith(
    { ...DRAFT, missing: ['MAKER', 'PICTURE'], maker: null, pictures: [], wasShown: true },
    { fields: [BATTERY, { ...BATTERY, id: 'f2', label: 'Weight', unit: 'g' }] },
  )

  await show()

  expect(parts()).toEqual([
    'About it, to doStill needed: the manufacturer or importer.Change about it',
    'Versions and prices, done1 version, ₹31,999Change versions and prices',
    'Pictures, to doStill needed: a picture.Change pictures',
    'Specifications, to do1 of 2 known. Shoppers see only those.Change specifications',
  ])
  const next = within(screen.getByRole('region', { name: 'Next step' }))
  expect(next.getByRole('heading', { name: 'Before it can go on sale' })).toBeTruthy()
  expect(next.getByText('It still needs the manufacturer or importer and a picture.')).toBeTruthy()
  expect(next.getByRole('link', { name: 'Go to About it' }).getAttribute('href')).toBe(
    '/admin/products/p1/edit',
  )
  expect(next.queryByRole('button')).toBeNull()
  // Shoppers saw it once, so its orders may need it.
  expect(screen.queryByRole('button', { name: 'Delete the draft' })).toBeNull()
})

it('leads a draft with only a picture missing to its pictures, in the box that stands out', async () => {
  shopWith({ ...DRAFT, missing: ['PICTURE'], pictures: [] })

  await show()

  const next = screen.getByRole('region', { name: 'Next step' })
  expect(next.className).toContain('border-2 border-primary-dark')
  expect(within(next).getByRole('link', { name: 'Go to Pictures' }).getAttribute('href')).toBe(
    '/admin/products/p1/pictures',
  )
})

it('leads a draft of many versions to their list for the units that arrived', async () => {
  shopWith({ ...DRAFT, skus: [BLACK, { ...BLACK, id: 's2', code: 'A56-BLU' }] })

  await show()

  expect(screen.getByRole('link', { name: 'Units arrived already' }).getAttribute('href')).toBe(
    '/admin/products/p1/versions',
  )
})

it('shows a product on sale with its versions first, and taking it off sale last', async () => {
  shopWith(
    {
      ...DRAFT,
      status: 'PUBLISHED',
      wasShown: true,
      skus: [BLACK, { ...BLACK, id: 's2', code: 'A56-BLU', pricePaise: 2_999_900 }],
    },
    { onHand: 2 },
  )

  await show()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Galaxy A56')
  expect(screen.queryByRole('navigation', { name: 'Steps' })).toBeNull()
  // Its state stands beside its name.
  expect(screen.getByRole('heading', { level: 1 }).parentElement?.textContent).toBe(
    'Galaxy A56On sale',
  )
  expect(screen.getByText('Samsung · Phones · 2 versions from ₹29,999')).toBeTruthy()
  expect(screen.getByRole('link', { name: /^See it in the shop/ }).getAttribute('href')).toBe(
    '/p/samsung-galaxy-a56',
  )
  const headings = screen.getAllByRole('heading', { level: 2 }).map((one) => one.textContent)
  expect(headings).toEqual([
    'Versions',
    'Pictures',
    'Specifications',
    'Description',
    'About it',
    'If it must go',
  ])
  expect(screen.getByRole('link', { name: 'Change the pictures' }).getAttribute('href')).toBe(
    '/admin/products/p1/pictures',
  )
  expect(screen.getByRole('button', { name: 'Take it off sale' })).toBeTruthy()
  expect(screen.getByRole('link', { name: '/p/samsung-galaxy-a56' })).toBeTruthy()
})

it('offers one that is not sold any more to be put on sale again', async () => {
  shopWith({ ...DRAFT, status: 'ARCHIVED', wasShown: true })

  await show()

  expect(screen.getByRole('heading', { name: 'Not sold any more' })).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Put it on sale' })).toBeTruthy()
  expect(screen.queryByRole('link', { name: /^See it in the shop/ })).toBeNull()
  // Shoppers cannot open its address now.
  expect(screen.queryByRole('link', { name: '/p/samsung-galaxy-a56' })).toBeNull()
})
