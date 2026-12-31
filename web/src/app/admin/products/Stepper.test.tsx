// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import type { SpecField } from '@/lib/category'
import type { Product } from '@/lib/product'
import { Stepper } from './Stepper'
import { firstMissing, isDone, stepAddress, versionsOf, type Step } from './steps'

afterEach(cleanup)

const COLOUR = { id: 'f1' } as SpecField
const WEIGHT = { id: 'f2' } as SpecField
const DRAFT = {
  id: 'p1',
  status: 'DRAFT',
  missing: ['PICTURE'],
  specifications: [{ field: 'f1', text: 'Black' }],
} as Product

const done = (product: Product, facts: SpecField[]) =>
  ([0, 1, 2, 3, 4] as Step[]).map((step) => isDone(step, product, facts))

it('marks a step done by what the product has, wherever the admin stands now', () => {
  expect(done(DRAFT, [COLOUR, WEIGHT])).toEqual([true, true, false, false, false])
  expect(done({ ...DRAFT, missing: ['GST_RATE', 'VERSION'] }, [COLOUR])).toEqual([
    false,
    false,
    true,
    true,
    false,
  ])
  // A category that asks for nothing leaves nothing to do in step 4.
  expect(done({ ...DRAFT, missing: [], status: 'PUBLISHED' }, [])).toEqual([
    true,
    true,
    true,
    true,
    true,
  ])
})

it('leads to the first step that a product cannot go on sale without', () => {
  expect(firstMissing(DRAFT)).toBe(2)
  expect(firstMissing({ ...DRAFT, missing: ['VERSION', 'MAKER'] })).toBe(0)
  expect(firstMissing({ ...DRAFT, missing: [] })).toBeNull()
})

it('knows the page of each step, and where the versions of a product stand', () => {
  expect(([0, 1, 2, 3, 4] as Step[]).map((step) => stepAddress('p1', step))).toEqual([
    '/admin/products/p1/edit',
    '/admin/products/p1/versions',
    '/admin/products/p1/pictures',
    '/admin/products/p1/specifications',
    '/admin/products/p1',
  ])
  expect(versionsOf(DRAFT)).toBe('/admin/products/p1/versions')
  expect(versionsOf({ ...DRAFT, status: 'PUBLISHED' })).toBe('/admin/products/p1')
})

it('says on a phone which step it is, and to screen readers what each one is', () => {
  render(<Stepper product={DRAFT} facts={[COLOUR, WEIGHT]} now={2} />)

  const steps = within(screen.getByRole('navigation', { name: 'Steps' }))
  expect(steps.getByText('Step 3 of 5: Pictures')).toBeTruthy()
  expect(steps.getAllByRole('listitem').map((step) => step.textContent)).toEqual([
    // A tick in place of the number of a step that is done.
    'About it, done',
    'Versions and prices, done',
    '3Pictures, now',
    '4Specifications, to do',
    '5Check and sell, to do',
  ])
  expect(
    steps.getByText('Pictures', { selector: 'span' }).parentElement!.getAttribute('aria-current'),
  ).toBe('step')
  expect(
    steps.getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')]),
  ).toEqual([
    ['About it, done', '/admin/products/p1/edit'],
    ['Versions and prices, done', '/admin/products/p1/versions'],
    ['4Specifications, to do', '/admin/products/p1/specifications'],
    ['5Check and sell, to do', '/admin/products/p1'],
  ])
})

it('leads nowhere before the product is added', () => {
  render(<Stepper product={null} facts={[]} now={0} />)

  expect(screen.queryAllByRole('link')).toEqual([])
  expect(screen.getByText('Step 1 of 5: About it')).toBeTruthy()
})
