// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Detail, Preview, StatePlaces } from '@/lib/delivery-areas'
import { standInApi } from '@/test/api'
import { AreaForm } from './AreaForm'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }))

beforeEach(() => void push.mockClear())
afterEach(cleanup)

const AREAS = '/api/v1/admin/inventory/delivery-areas'
const NEW_PREVIEW = '/api/v1/admin/inventory/delivery-areas/preview'
const AREA = '/api/v1/admin/inventory/delivery-areas/{id}'
const PREVIEW = '/api/v1/admin/inventory/delivery-areas/{id}/preview'

const PLACES: StatePlaces[] = [
  {
    state: 'UTTAR_PRADESH',
    pincodes: 3,
    districts: [
      { name: 'Northfield', pincodes: 2 },
      { name: 'Southfield', pincodes: 1 },
    ],
  },
  // Districts of the same name stand in several states, such as Aurangabad in Bihar and in Maharashtra.
  {
    state: 'GOA',
    pincodes: 2,
    districts: [
      { name: 'Northfield', pincodes: 1 },
      { name: 'Seaside', pincodes: 1 },
    ],
  },
]

const MOVES: Preview = {
  moves: [
    { from: 'Everywhere else', to: 'Lucknow city', pincodes: 2, first: ['999001', '999002'] },
  ],
  answersFor: 2,
  unknownPincodes: [],
  withoutPointCount: 0,
  withoutPoint: [],
}

const LUCKNOW: Detail = {
  id: 'a',
  name: 'Lucknow city',
  everywhereElse: false,
  rule: 'IN_DAYS',
  fewestDays: 2,
  mostDays: 2,
  cashOnDelivery: true,
  version: 3,
  parts: {
    states: [],
    districts: [],
    pincodes: ['999003'],
    circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 15000, pincodes: 2 }],
  },
  answersFor: 3,
  answered: [],
  unknownPincodes: [],
}

const field = (label: string) => screen.getByLabelText<HTMLInputElement>(label)
async function type(label: string, text: string) {
  await userEvent.clear(field(label))
  if (text) await userEvent.type(field(label), text)
}
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
/** Presses the tile of a part of what the area covers, such as "A circle None". */
const openPart = (name: string) =>
  userEvent.click(screen.getByRole('button', { name: new RegExp(`^${name} `) }))
const said = () =>
  [...screen.getByRole('status').querySelectorAll('p')].map((line) => line.textContent)

/** A circle of 15 km, two days and Cash on Delivery, as the owner asked for. */
async function fillTheCity() {
  await type('Name', 'Lucknow city')
  await openPart('A circle')
  await press('Add a circle')
  await type('Middle point', '26.8, 80.9')
  await type('Radius in km', '15')
  await userEvent.click(screen.getByRole('radio', { name: 'Yes, in a number of days' }))
  await type('Fewest days', '2')
  await type('Most days', '2')
  await userEvent.click(screen.getByRole('checkbox', { name: 'Offer Cash on Delivery here' }))
}

const CITY_FORM = {
  name: 'Lucknow city',
  parts: {
    states: [],
    districts: [],
    pincodes: [],
    circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 15000 }],
  },
  rule: 'IN_DAYS',
  fewestDays: 2,
  mostDays: 2,
  cashOnDelivery: true,
}

it('asks its questions in numbered boxes, with What changes and what shoppers will read at the right', async () => {
  standInApi()
  render(<AreaForm places={PLACES} />)

  const form = screen.getByRole('form', { name: 'Add a delivery area' })
  expect(
    within(form)
      .getAllByRole('region')
      .map((box) => box.getAttribute('aria-label')),
  ).toEqual([
    'What do you call it?',
    'What does it cover?',
    'Do we deliver there?',
    'Where in the list?',
    'What changes',
    'What shoppers will read',
  ])
  // Each question says its own number, in order; the two boxes at the right have none.
  expect(
    within(form)
      .getAllByRole('region')
      .map((box) => box.querySelector('[aria-hidden]')?.textContent ?? null)
      .slice(0, 4),
  ).toEqual(['1', '2', '3', '4'])
  expect(
    within(screen.getByRole('list', { name: 'What does it cover?' }))
      .getAllByRole('button')
      .map((tile) => tile.textContent),
  ).toEqual(['Whole states 0 chosen', 'Districts 0 chosen', 'Pincodes 0 typed', 'A circle None'])
  expect(screen.getByRole('region', { name: 'What changes' }).className).toContain(
    'border-2 border-primary-dark',
  )
  const reads = within(screen.getByRole('region', { name: 'What shoppers will read' }))
  expect(
    reads.getByText('We cannot say yet how long delivery to the district of their pincode takes.'),
  ).toBeTruthy()

  await userEvent.click(screen.getByRole('radio', { name: 'Yes, in a number of days' }))
  expect(
    reads.getByText('Type the fewest and the most days, and the sentence stands here.'),
  ).toBeTruthy()
  await type('Fewest days', '2')
  await type('Most days', '3')
  await userEvent.click(screen.getByRole('checkbox', { name: 'Offer Cash on Delivery here' }))
  expect(
    reads.getByText(
      'Delivery to the district of their pincode in 2 to 3 days. Cash on Delivery is available.',
    ),
  ).toBeTruthy()
})

it('opens and closes a part with its tile, which counts what is chosen in it', async () => {
  standInApi()
  render(<AreaForm places={PLACES} />)

  const tile = () => screen.getByRole('button', { name: /^A circle / })
  expect(tile().getAttribute('aria-expanded')).toBe('false')
  expect(tile().className).toContain('border-border bg-card')
  expect(screen.queryByRole('button', { name: 'Add a circle' })).toBeNull()
  await openPart('A circle')
  expect(tile().getAttribute('aria-expanded')).toBe('true')
  expect(tile().className).toContain('border-primary-dark bg-secondary')
  await press('Add a circle')
  await press('Add a circle')
  expect(tile().textContent).toBe('A circle 2 circles')
  await openPart('A circle')
  expect(screen.queryByLabelText('Middle point')).toBeNull()
  expect(tile().textContent).toBe('A circle 2 circles')
})

it('opens a closed part that has a mistake, and gives its field the focus', async () => {
  standInApi()
  render(<AreaForm places={PLACES} />)
  await type('Name', 'Far away')
  await openPart('A circle')
  await press('Add a circle')
  await type('Middle point', '51.5, -0.1')
  await type('Radius in km', '15')
  await openPart('A circle')

  await press('Show what changes')

  expect(document.activeElement).toBe(field('Middle point'))
})

it('shows how many pincodes move before it adds an area, and adds what it showed', async () => {
  const api = standInApi()
  api.answers('post', NEW_PREVIEW, MOVES)
  api.answers('post', AREAS, { id: 'a' })
  render(<AreaForm places={PLACES} />)
  expect(screen.queryByRole('button', { name: 'Add the area' })).toBeNull()

  await fillTheCity()
  await press('Show what changes')

  await vi.waitFor(() =>
    expect(said()).toEqual([
      '2 pincodes move from Everywhere else to Lucknow city: 999001 and 999002.',
      'Lucknow city would answer for 2 pincodes.',
    ]),
  )
  expect(api.sent).toEqual([{ ...CITY_FORM, place: 'FIRST' }])

  await press('Add the area')

  await vi.waitFor(() => expect(push).toHaveBeenCalledWith('/admin/delivery-areas'))
  expect(api.calls.filter((call) => !call.includes('csrf'))).toEqual([
    `POST ${NEW_PREVIEW}`,
    `POST ${AREAS}`,
  ])
  expect(api.sent[1]).toEqual(api.sent[0])
})

it('asks again after any change, so that what it saves is what it showed', async () => {
  const api = standInApi()
  api.answers('post', NEW_PREVIEW, MOVES)
  render(<AreaForm places={PLACES} />)
  await fillTheCity()
  await userEvent.click(screen.getByRole('radio', { name: 'Last, just above Everywhere else' }))
  await press('Show what changes')
  await vi.waitFor(() => expect(screen.getByRole('button', { name: 'Add the area' })).toBeTruthy())
  expect(api.sent).toEqual([{ ...CITY_FORM, place: 'LAST' }])

  await type('Radius in km', '20')

  expect(screen.queryByRole('button', { name: 'Add the area' })).toBeNull()
  expect(said()).toEqual([])
})

it('offers Cash on Delivery only with days, and never sends it for the other answers', async () => {
  const api = standInApi()
  api.answers('post', NEW_PREVIEW, MOVES)
  render(<AreaForm places={PLACES} />)
  const cash = () =>
    screen.getByRole<HTMLInputElement>('checkbox', { name: 'Offer Cash on Delivery here' })
  expect(cash().disabled).toBe(true)

  await fillTheCity()
  expect(cash().checked).toBe(true)
  await userEvent.click(screen.getByRole('radio', { name: 'No, not yet' }))

  expect(cash().checked).toBe(false)
  expect(cash().disabled).toBe(true)
  await userEvent.click(screen.getByRole('radio', { name: 'Yes, in a number of days' }))
  expect(cash().checked).toBe(false)
  await userEvent.click(screen.getByRole('radio', { name: 'Not decided yet' }))
  await press('Show what changes')
  await vi.waitFor(() => expect(api.sent).toHaveLength(1))
  expect(api.sent[0]).toMatchObject({ rule: 'NOT_DECIDED', cashOnDelivery: false })
  expect(api.sent[0]).not.toHaveProperty('fewestDays')
})

it('finds mistakes before it asks, each at its field, and focuses the first', async () => {
  const api = standInApi()
  render(<AreaForm places={PLACES} />)

  await press('Show what changes')

  expect(screen.getByRole('alert').textContent).toBe(
    'An area covers at least one state, district, pincode or circle. Please choose what it covers.',
  )
  expect(field('Name').getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(field('Name'))

  await type('Name', 'Lucknow city')
  await openPart('A circle')
  await press('Add a circle')
  await type('Middle point', '51.5, -0.1')
  await type('Radius in km', '600')
  await press('Show what changes')

  expect(screen.queryByRole('alert')).toBeNull()
  expect(
    screen.getByText('Write the middle as two numbers, such as 28.61, 77.21, inside India.'),
  ).toBeTruthy()
  expect(screen.getByText('From 1 to 500 km.')).toBeTruthy()
  expect(document.activeElement).toBe(field('Middle point'))
  expect(api.calls).toEqual([])
})

it('puts the mistakes that the API found at their fields', async () => {
  const api = standInApi()
  render(<AreaForm places={PLACES} />)
  await fillTheCity()
  api.refuses('post', NEW_PREVIEW, 'area_name_taken', 409)

  await press('Show what changes')

  await vi.waitFor(() =>
    expect(
      screen.getByText(
        'There is a delivery area with this name already. Please choose another name.',
      ),
    ).toBeTruthy(),
  )
  expect(field('Name').getAttribute('aria-invalid')).toBe('true')

  api.refuses('post', NEW_PREVIEW, 'validation_failed', 400, [
    { field: 'parts.circles[0].radiusMetres', code: 'out_of_range' },
  ])
  await press('Show what changes')

  await vi.waitFor(() => expect(field('Radius in km').getAttribute('aria-invalid')).toBe('true'))
  expect(screen.getByText('This is too small or too large.')).toBeTruthy()
  expect(field('Name').getAttribute('aria-invalid')).toBeNull()
})

it('covers whole states, districts chosen by their state, and pasted pincodes', async () => {
  const api = standInApi()
  api.answers('post', NEW_PREVIEW, MOVES)
  render(<AreaForm places={PLACES} />)
  await type('Name', 'North')
  await openPart('Whole states')
  const states = screen.getByRole('group', { name: 'Whole states' })
  expect(within(states).getAllByRole('checkbox')).toHaveLength(36)
  await userEvent.click(within(states).getByRole('checkbox', { name: 'Goa (2 pincodes)' }))
  expect(within(states).getByRole('checkbox', { name: 'Kerala (0 pincodes)' })).toBeTruthy()

  await openPart('Districts')
  await userEvent.selectOptions(field('State of the district'), 'UTTAR_PRADESH')
  const districts = screen.getByRole('group', { name: 'Districts of Uttar Pradesh' })
  expect(
    within(districts)
      .getAllByRole('checkbox')
      .map((box) => box.parentElement!.textContent),
  ).toEqual(['Northfield (2 pincodes)', 'Southfield (1 pincode)'])
  await userEvent.click(
    within(districts).getByRole('checkbox', { name: 'Northfield (2 pincodes)' }),
  )
  await userEvent.click(within(districts).getByRole('checkbox', { name: 'Southfield (1 pincode)' }))
  await userEvent.selectOptions(field('State of the district'), 'GOA')
  expect(screen.queryByRole('group', { name: 'Districts of Uttar Pradesh' })).toBeNull()
  await userEvent.click(screen.getByRole('checkbox', { name: 'Northfield (1 pincode)' }))
  await press('Remove Northfield, Goa')
  expect(
    within(screen.getByRole('list', { name: 'Chosen districts' }))
      .getAllByRole('listitem')
      .map((item) => item.firstChild!.textContent),
  ).toEqual(['Northfield, Uttar Pradesh', 'Southfield, Uttar Pradesh'])
  await press('Remove Southfield, Uttar Pradesh')
  await userEvent.selectOptions(field('State of the district'), 'UTTAR_PRADESH')
  expect(
    screen.getByRole<HTMLInputElement>('checkbox', { name: 'Southfield (1 pincode)' }).checked,
  ).toBe(false)
  expect(
    screen.getByRole<HTMLInputElement>('checkbox', { name: 'Northfield (2 pincodes)' }).checked,
  ).toBe(true)

  await openPart('Pincodes')
  await userEvent.type(field('Pincodes (0)'), '999001, 999002\n999001')
  expect(field('Pincodes (2)')).toBeTruthy()
  await press('Show what changes')

  await vi.waitFor(() => expect(api.sent).toHaveLength(1))
  expect(api.sent[0]).toMatchObject({
    parts: {
      states: ['GOA'],
      districts: [{ state: 'UTTAR_PRADESH', name: 'Northfield' }],
      pincodes: ['999001', '999002'],
      circles: [],
    },
  })
})

it('changes an area with the version that it showed, and leaves the place in the list alone', async () => {
  const api = standInApi()
  api.answers('post', PREVIEW, { ...MOVES, moves: [] })
  api.answers('put', AREA, undefined)
  render(<AreaForm area={LUCKNOW} places={PLACES} />)
  expect(field('Name').value).toBe('Lucknow city')
  expect(field('Middle point').value).toBe('26.8, 80.9')
  expect(field('Radius in km').value).toBe('15')
  expect(field('Pincodes (1)').value).toBe('999003')
  expect(screen.queryByRole('group', { name: 'Where in the list?' })).toBeNull()

  await type('Most days', '3')
  await press('Show what changes')
  await vi.waitFor(() => expect(said()[0]).toBe('No pincode moves.'))
  await press('Save')

  await vi.waitFor(() => expect(push).toHaveBeenCalledWith('/admin/delivery-areas'))
  expect(api.calls.filter((call) => !call.includes('csrf'))).toEqual([
    `POST ${AREAS}/a/preview?version=3`,
    `PUT ${AREAS}/a?version=3`,
  ])
  const form = {
    ...CITY_FORM,
    parts: { ...CITY_FORM.parts, pincodes: ['999003'] },
    mostDays: 3,
  }
  expect(api.sent).toEqual([{ form }, form])
})

it('keeps what was typed when somebody else was faster, and asks again', async () => {
  const api = standInApi()
  api.answers('post', PREVIEW, MOVES)
  api.refuses('put', AREA, 'concurrent_update', 409)
  render(<AreaForm area={LUCKNOW} places={PLACES} />)
  await type('Name', 'Lucknow and around')
  await press('Show what changes')
  await vi.waitFor(() => expect(screen.getByRole('button', { name: 'Save' })).toBeTruthy())

  await press('Save')

  await vi.waitFor(() =>
    expect(screen.getByRole('alert').textContent).toBe(
      'Somebody changed this at the same time. Please load the page again and repeat your change.',
    ),
  )
  expect(field('Name').value).toBe('Lucknow and around')
  expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
  expect(push).not.toHaveBeenCalled()
})
