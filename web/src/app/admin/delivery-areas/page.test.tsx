// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Listed, Overview } from '@/lib/delivery-areas'
import { standInApi } from '@/test/api'
import DeliveryAreasPage from './page'

const refresh = vi.hoisted(() => vi.fn())
const notFound = vi.hoisted(() =>
  vi.fn(() => {
    throw new Error('not found')
  }),
)
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  notFound,
  usePathname: () => '/admin/delivery-areas',
  useRouter: () => ({ refresh }),
}))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const AREAS = '/api/v1/admin/inventory/delivery-areas'
const ORDER = '/api/v1/admin/inventory/delivery-areas/order'

const area = (id: string, name: string, changes: Partial<Listed> = {}): Listed => ({
  id,
  name,
  everywhereElse: false,
  rule: 'IN_DAYS',
  fewestDays: 2,
  mostDays: 4,
  cashOnDelivery: false,
  version: 0,
  covers: { states: 0, districts: 0, pincodes: 3, circles: 0 },
  answersFor: 3,
  coveredAbove: 0,
  ...changes,
})
const REST = area('rest', 'Everywhere else', {
  everywhereElse: true,
  rule: 'NOT_DECIDED',
  fewestDays: null,
  mostDays: null,
  covers: { states: 0, districts: 0, pincodes: 0, circles: 0 },
  answersFor: 19000,
})
const CITY = area('a', 'Lucknow city', {
  cashOnDelivery: true,
  covers: { states: 0, districts: 0, pincodes: 0, circles: 1 },
  answersFor: 41,
})
const COURIER = area('b', 'Courier list', {
  fewestDays: 3,
  mostDays: 3,
  covers: { states: 0, districts: 1, pincodes: 14, circles: 0 },
  answersFor: 1,
  coveredAbove: 2,
})
const LADAKH = area('c', 'Ladakh', {
  rule: 'NOT_DELIVERED',
  fewestDays: null,
  mostDays: null,
  covers: { states: 1, districts: 0, pincodes: 0, circles: 0 },
})

function shopWith(items: Listed[], changes: Partial<Overview> = {}) {
  const api = standInApi()
  api.answers('get', AREAS, { version: 5, pincodes: 19045, withoutPoint: 0, items, ...changes })
  return api
}

const open = async () => render(await DeliveryAreasPage())

/** What the list says after a move. The check of a pincode has a status region of its own. */
const news = () =>
  within(
    screen.getByRole('region', { name: 'The first area that covers a pincode answers' }),
  ).getByRole('status').textContent

const table = () => within(screen.getByRole('table'))
const rowsOf = () =>
  table()
    .getAllByRole('row')
    .slice(1)
    .map((row) =>
      within(row)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    )
const cards = () =>
  within(
    screen.getByRole('list', { name: 'The areas, in the order in which they answer' }),
  ).getAllByRole('listitem')

it('shows the areas in a table in the order in which they answer, each with what shoppers read', async () => {
  shopWith([CITY, COURIER, LADAKH, REST])

  await open()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Delivery areas')
  expect(
    screen.getByText(
      '2 areas promise days. 1 area is not delivered to. Everywhere else is not decided yet.',
    ),
  ).toBeTruthy()
  expect(screen.getByRole('heading', { level: 2, name: 'What does a shopper read?' })).toBeTruthy()
  expect(screen.getByText('Move an area up to let it answer before the others.')).toBeTruthy()
  expect(
    table()
      .getAllByRole('columnheader')
      .map((head) => head.textContent),
  ).toEqual(['Place', 'Area', 'Shoppers read', 'Cash', 'Pincodes', 'Change'])
  expect(rowsOf()).toEqual([
    ['1', 'Lucknow city1 circle', '2 to 4 days', 'Yes', '41', 'Change Lucknow city'],
    [
      '2',
      'Courier list1 district and 14 pincodes',
      '3 days',
      'No',
      '12 more answer above',
      'Change Courier list',
    ],
    ['3', 'Ladakh1 state', 'Not delivered', 'No', '3', 'Change Ladakh'],
    [
      '4Always last',
      'Everywhere elseWhat no area above covers',
      'Not decided',
      'No',
      '19,000',
      'Change Everywhere else',
    ],
  ])
  expect(table().getByRole('link', { name: 'Change Lucknow city' }).getAttribute('href')).toBe(
    '/admin/delivery-areas/a',
  )
  expect(table().getByRole('link', { name: 'Change Everywhere else' }).getAttribute('href')).toBe(
    '/admin/delivery-areas/rest',
  )
  expect(screen.getByRole('link', { name: 'Add an area' }).getAttribute('href')).toBe(
    '/admin/delivery-areas/new',
  )
  expect(screen.queryByText(/knows no pincodes/)).toBeNull()
  expect(screen.queryByText(/no point/)).toBeNull()
})

it('shows the same areas as a numbered list on a phone', async () => {
  shopWith([CITY, COURIER, LADAKH, REST])

  await open()

  expect(cards().map((card) => card.textContent)).toEqual([
    '1.Lucknow city2 to 4 days1 circleAnswers for 41 pincodes. Cash on Delivery.' +
      'Move down Lucknow cityChange Lucknow city',
    '2.Courier list3 days1 district and 14 pincodesAnswers for 1 pincode. 2 more answer above. ' +
      'No Cash on Delivery.Move up Courier listMove down Courier listChange Courier list',
    '3.LadakhNot delivered1 stateAnswers for 3 pincodes. No Cash on Delivery.' +
      'Move up LadakhChange Ladakh',
    '4.Everywhere elseNot decidedWhat no area above covers Always last.Answers for 19,000 pincodes. ' +
      'No Cash on Delivery.Change Everywhere else',
  ])
})

it('moves an area up or down, but never Everywhere else, and never past the ends', async () => {
  shopWith([CITY, COURIER, LADAKH, REST])

  await open()

  const moves = [
    'Move down Lucknow city',
    'Move up Courier list',
    'Move down Courier list',
    'Move up Ladakh',
  ]
  expect(
    table()
      .getAllByRole('button')
      .map((button) => button.getAttribute('aria-label')),
  ).toEqual(moves)
  expect(within(cards()[0]!).getByRole('button').textContent).toBe(moves[0])
})

it('sends the whole order with the version that the page showed, and says what happened', async () => {
  const api = shopWith([CITY, COURIER, LADAKH, REST])
  api.answers('put', ORDER, undefined)
  await open()

  await userEvent.click(table().getByRole('button', { name: 'Move down Lucknow city' }))

  await vi.waitFor(() => expect(news()).toBe('Lucknow city is one place lower now.'))
  expect(api.calls).toContain(`PUT ${ORDER}?version=5`)
  expect(api.sent).toEqual([{ areas: ['b', 'a', 'c'] }])
  expect(refresh).toHaveBeenCalledOnce()
  expect(document.activeElement).toBe(
    screen.getByRole('heading', { name: 'The first area that covers a pincode answers' }),
  )

  await userEvent.click(table().getByRole('button', { name: 'Move up Ladakh' }))

  await vi.waitFor(() => expect(news()).toBe('Ladakh is one place higher now.'))
  expect(api.sent.at(-1)).toEqual({ areas: ['a', 'c', 'b'] })
})

it('says why a move was refused, and reads the list again', async () => {
  const api = shopWith([CITY, COURIER, REST])
  api.refuses('put', ORDER, 'concurrent_update', 409)
  await open()

  await userEvent.click(table().getByRole('button', { name: 'Move up Courier list' }))

  await vi.waitFor(() =>
    expect(screen.getByRole('alert').textContent).toBe(
      'Somebody changed this at the same time. Please load the page again and repeat your change.',
    ),
  )
  expect(news()).toBe('')
  expect(refresh).toHaveBeenCalledOnce()
})

it('has nothing to move with a single area, and says so when there is none yet', async () => {
  shopWith([CITY, REST])
  await open()
  expect(screen.queryByRole('button', { name: /^Move / })).toBeNull()
  cleanup()

  shopWith([REST])
  await open()
  expect(screen.getByText('There is no area yet. Everywhere else is not decided yet.')).toBeTruthy()
  expect(screen.queryByRole('button', { name: /^Move / })).toBeNull()
})

it('says that every pincode is unknown until somebody brings the directory in', async () => {
  shopWith([REST], { pincodes: 0 })

  await open()

  expect(
    screen.getByText(/The shop knows no pincodes yet, so every shopper reads that we do not know/),
  ).toBeTruthy()
  expect(screen.getByText(/import-pincodes/)).toBeTruthy()
})

it('says how many pincodes no circle can cover, because they have no point', async () => {
  shopWith([REST], { withoutPoint: 1312 })
  await open()
  expect(
    screen.getByText(
      '1,312 pincodes of the directory have no point, so no circle covers them. Add them to an area by their pincodes.',
    ),
  ).toBeTruthy()
  cleanup()

  shopWith([REST], { withoutPoint: 1 })
  await open()
  expect(
    screen.getByText(
      '1 pincode of the directory has no point, so no circle covers it. Add it to an area by its pincode.',
    ),
  ).toBeTruthy()
})

it('says Yes for cash only on the areas that offer it', async () => {
  shopWith([COURIER, LADAKH, REST])

  await open()

  expect(rowsOf().map((cells) => cells[3])).toEqual(['No', 'No', 'No'])
  for (const card of cards()) expect(card.textContent).toContain('No Cash on Delivery.')
})

it('is not there for somebody who is no admin', async () => {
  const api = standInApi()
  api.refuses('get', AREAS, 'forbidden', 403)

  await expect(open()).rejects.toThrow('not found')
})

it('says what went wrong, with the reference, when the areas do not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  const api = standInApi()
  api.refuses('get', AREAS, 'service_unavailable', 503)

  await open()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})
