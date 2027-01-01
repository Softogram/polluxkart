// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { CourierForm, type Courier } from './CourierForm'

const push = vi.hoisted(() => vi.fn())
const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push, refresh }) }))

beforeEach(() => {
  push.mockClear()
  refresh.mockClear()
})
afterEach(cleanup)

const PAGE = 'https://courier.example/track/{number}'
const SWIFT: Courier = {
  id: '3',
  version: 2,
  name: 'Swift Parcels',
  trackingPage: PAGE,
  status: 'OFFERED',
}

function shop() {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/shipping/couriers', { id: '7' })
  api.answers('put', '/api/v1/admin/shipping/couriers/{id}', undefined)
  return api
}

const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const page = () => screen.getByLabelText<HTMLInputElement>('Tracking page (optional)')

it('adds a courier, and opens its page to try a tracking number', async () => {
  const api = shop()
  render(<CourierForm />)

  await userEvent.type(screen.getByLabelText('Name'), 'Swift Parcels')
  // userEvent reads a curly bracket as the start of a key, so it is pasted.
  await userEvent.click(page())
  await userEvent.paste(PAGE)
  await press('Add the courier')

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/couriers/7'))
  expect(api.sent).toEqual([{ name: 'Swift Parcels', trackingPage: PAGE }])
})

it('sends no tracking page when the field is left empty', async () => {
  const api = shop()
  render(<CourierForm />)

  await userEvent.type(screen.getByLabelText('Name'), 'Town Post')
  await userEvent.type(page(), '   ')
  await press('Add the courier')

  await vi.waitFor(() => expect(push).toHaveBeenCalledOnce())
  expect(api.sent).toEqual([{ name: 'Town Post', trackingPage: null }])
})

it('changes a courier, begins with what it has, and says that it saved', async () => {
  const api = shop()
  render(<CourierForm courier={SWIFT} />)

  expect(page().value).toBe(PAGE)
  await userEvent.type(screen.getByLabelText('Name'), ' Express')
  await press('Save')

  expect(await screen.findByText('Saved.')).toBeTruthy()
  expect(api.calls).toContain('PUT /api/v1/admin/shipping/couriers/3?version=2')
  expect(api.sent).toEqual([{ name: 'Swift Parcels Express', trackingPage: PAGE }])
  expect(refresh).toHaveBeenCalledOnce()
  expect(push).not.toHaveBeenCalled()
})

it('takes the tracking page away when its field is emptied', async () => {
  const api = shop()
  render(<CourierForm courier={SWIFT} />)

  await userEvent.clear(page())
  await press('Save')

  await vi.waitFor(() => expect(refresh).toHaveBeenCalledOnce())
  expect(api.sent).toEqual([{ name: 'Swift Parcels', trackingPage: null }])
})

it.each([
  [
    'tracking_page_not_https',
    'Tracking page (optional)',
    /^A tracking page begins with https:\/\//,
  ],
  ['tracking_page_without_number', 'Tracking page (optional)', /^Please write \{number\} once/],
  [
    'tracking_page_invalid',
    'Tracking page (optional)',
    /^This is not a web address that a browser can open/,
  ],
  [
    'tracking_page_number_too_early',
    'Tracking page (optional)',
    /^Please write \{number\} after the name/,
  ],
  ['courier_exists', 'Name', /^There is a courier with this name already/],
] as const)('shows %s under its field', async (code, field, sentence) => {
  shop().refuses(
    'post',
    '/api/v1/admin/shipping/couriers',
    code,
    code === 'courier_exists' ? 409 : 400,
  )
  render(<CourierForm />)

  await userEvent.type(screen.getByLabelText('Name'), 'Swift')
  await userEvent.type(page(), 'http://courier.example/track')
  await press('Add the courier')

  expect(await screen.findByText(sentence)).toBeTruthy()
  expect(screen.getByLabelText(field).getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByLabelText(field)).toBe(document.activeElement)
  expect(push).not.toHaveBeenCalled()
})

it('keeps what was typed when somebody else was faster', async () => {
  shop().refuses('put', '/api/v1/admin/shipping/couriers/{id}', 'concurrent_update', 409)
  render(<CourierForm courier={SWIFT} />)

  await userEvent.type(screen.getByLabelText('Name'), ' Express')
  await press('Save')

  expect((await screen.findByRole('alert')).textContent).toContain('load the page again')
  expect(screen.getByLabelText<HTMLInputElement>('Name').value).toBe('Swift Parcels Express')
  expect(screen.queryByText('Saved.')).toBeNull()
  expect(refresh).not.toHaveBeenCalled()
})

it('takes back "Saved." when the next save fails', async () => {
  const api = shop()
  render(<CourierForm courier={SWIFT} />)
  await press('Save')
  expect(await screen.findByText('Saved.')).toBeTruthy()

  api.refuses('put', '/api/v1/admin/shipping/couriers/{id}', 'tracking_page_not_https', 400)
  await press('Save')

  expect(await screen.findByText(/^A tracking page begins with https:\/\//)).toBeTruthy()
  expect(screen.queryByText('Saved.')).toBeNull()
})

it('needs a name before it sends anything', async () => {
  const api = shop()
  render(<CourierForm />)

  await press('Add the courier')

  expect(await screen.findByText('Please fill this in.')).toBeTruthy()
  expect(api.calls).toEqual([])
})
