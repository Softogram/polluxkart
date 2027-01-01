// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { KINDS, type SpecField, type SpecKind } from '@/lib/category'
import { standInApi } from '@/test/api'
import { SpecFieldForm } from './SpecFieldForm'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push }) }))

beforeEach(() => void push.mockClear())
afterEach(cleanup)

const SIZE: SpecField = {
  id: '5',
  version: 4,
  key: 'display-size',
  kind: 'NUMBER',
  label: 'Display size',
  group: 'Display',
  unit: 'inches',
  choices: [],
  filterable: true,
  comparable: false,
  variant: false,
}

function shop() {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/catalog/categories/{id}/fields', { id: '7' })
  api.answers('put', '/api/v1/admin/catalog/categories/{id}/fields/{field}', undefined)
  return api
}

const kind = (name: string) => screen.getByRole<HTMLInputElement>('radio', { name })
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

it('adds a colour, with one version of the product for each', async () => {
  const api = shop()
  render(<SpecFieldForm category="1" groups={['Display']} />)

  await userEvent.type(screen.getByLabelText('Name'), 'Colour')
  await userEvent.type(screen.getByLabelText('Heading'), 'Body')
  await userEvent.type(screen.getByLabelText('The list'), 'Black\nBlue')
  await userEvent.click(screen.getByLabelText('Filter products by it'))
  await userEvent.click(screen.getByLabelText(/^Choose a version by it/))
  await press('Add the specification')

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/categories/1'))
  expect(api.sent).toEqual([
    {
      kind: 'CHOICE',
      label: 'Colour',
      group: 'Body',
      unit: null,
      choices: ['Black', 'Blue'],
      filterable: true,
      comparable: false,
      variant: true,
    },
  ])
})

it('asks only for what fits the kind', async () => {
  shop()
  render(<SpecFieldForm category="1" groups={[]} />)

  expect(kind('One of a list, such as a colour').checked).toBe(true)
  expect(screen.getByText('This cannot be changed later.')).toBeTruthy()
  await userEvent.click(kind('A number, such as 6.1 inches'))
  expect(screen.getByLabelText('Unit (optional)')).toBeTruthy()
  expect(screen.queryByLabelText('The list')).toBeNull()
  expect(screen.getAllByRole('checkbox')).toHaveLength(2)

  await userEvent.click(kind('A text of any kind'))
  expect(screen.queryByLabelText('Unit (optional)')).toBeNull()
  expect(screen.getAllByRole('checkbox')).toHaveLength(1)
})

it('changes everything but the kind, and begins with what it was', async () => {
  const api = shop()
  render(<SpecFieldForm category="1" field={SIZE} groups={[]} />)

  expect(kind('A number, such as 6.1 inches').checked).toBe(true)
  expect(Object.keys(KINDS).map((one) => kind(KINDS[one as SpecKind]).disabled)).toEqual([
    true,
    true,
    true,
    true,
  ])
  expect(
    screen.getByText('This stays, because the products have values of this kind.'),
  ).toBeTruthy()
  await userEvent.clear(screen.getByLabelText('Name'))
  await userEvent.type(screen.getByLabelText('Name'), 'Screen')
  await userEvent.click(screen.getByLabelText('Compare products by it'))
  await press('Save')

  await vi.waitFor(() => expect(push).toHaveBeenCalledOnce())
  expect(api.calls).toContain('PUT /api/v1/admin/catalog/categories/1/fields/5?version=4')
  expect(api.sent).toEqual([
    {
      kind: 'NUMBER',
      label: 'Screen',
      group: 'Display',
      unit: 'inches',
      choices: [],
      filterable: true,
      comparable: true,
      variant: false,
    },
  ])
})

it('says what the API did not accept', async () => {
  shop().refuses(
    'post',
    '/api/v1/admin/catalog/categories/{id}/fields',
    'spec_field_contradiction',
    400,
  )
  render(<SpecFieldForm category="1" groups={[]} />)

  await userEvent.type(screen.getByLabelText('Name'), 'Colour')
  await userEvent.type(screen.getByLabelText('Heading'), 'Body')
  await userEvent.type(screen.getByLabelText('The list'), 'Black\nBlack')
  await press('Add the specification')

  expect((await screen.findByRole('alert')).textContent).toContain('each line must be different')
  expect(push).not.toHaveBeenCalled()
})

it('shows what shoppers will see, while it is filled in', async () => {
  shop()
  render(<SpecFieldForm category="1" groups={[]} />)
  const seen = () => within(screen.getByRole('region', { name: 'What shoppers will see' }))

  expect(seen().getByText('It, under its heading: one of the list.')).toBeTruthy()
  expect(seen().getAllByText('Not there.')).toHaveLength(2)

  await userEvent.type(screen.getByLabelText('Name'), 'Colour')
  await userEvent.type(screen.getByLabelText('Heading'), 'Body')
  await userEvent.type(screen.getByLabelText('The list'), 'Black\nBlue')
  await userEvent.click(screen.getByLabelText('Filter products by it'))
  await userEvent.click(screen.getByLabelText(/^Choose a version by it/))

  expect(seen().getByText('Colour, under Body: one of Black, Blue.')).toBeTruthy()
  expect(seen().getByText('A choice of versions by Colour.')).toBeTruthy()
  expect(seen().getByText('Colour, to choose from.')).toBeTruthy()

  await userEvent.click(kind('A number, such as 6.1 inches'))
  await userEvent.type(screen.getByLabelText('Unit (optional)'), 'GB')
  expect(seen().getByText('Colour, under Body: a number in GB.')).toBeTruthy()
  expect(seen().getByText('Colour, to choose from and to.')).toBeTruthy()
  expect(seen().queryByText(/A choice of versions/)).toBeNull()
})
