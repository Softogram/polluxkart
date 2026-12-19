// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { DeviceList } from './DeviceList'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const LAPTOP = {
  id: '1',
  name: 'Firefox on Windows',
  current: true,
  signedIn: '1 December 2026 at 9:00 am',
  lastUsed: '20 December 2026 at 3:05 pm',
}
const PHONE = { ...LAPTOP, id: '2', name: 'Chrome on Android', current: false }

function shop() {
  const api = standInApi()
  api.answers('get', '/api/v1/csrf', undefined)
  api.answers('delete', '/api/v1/me/sessions/{id}', undefined)
  api.answers('post', '/api/v1/auth/logout-others', undefined)
  return api
}

it('marks this device, which has no button', () => {
  render(<DeviceList devices={[LAPTOP, PHONE]} />)

  const [laptop, phone] = screen.getAllByRole('listitem')
  expect(laptop!.textContent).toContain('This device')
  expect(within(laptop!).queryByRole('button')).toBeNull()
  expect(phone!.textContent).not.toContain('This device')
  expect(phone!.textContent).toContain('Last used on 20 December 2026 at 3:05 pm')
})

it('offers nothing to sign out when there is no other device', () => {
  render(<DeviceList devices={[LAPTOP]} />)

  expect(screen.queryByRole('button')).toBeNull()
})

it.each([
  [
    'Sign out Chrome on Android',
    'DELETE /api/v1/me/sessions/2',
    'Chrome on Android is signed out.',
  ],
  [
    'Sign out everywhere else',
    'POST /api/v1/auth/logout-others',
    'All other devices are signed out.',
  ],
])('%s, and says so', async (button, call, news) => {
  const api = shop()
  render(<DeviceList devices={[LAPTOP, PHONE]} />)

  await userEvent.click(screen.getByRole('button', { name: button }))

  expect((await screen.findByText(news)).getAttribute('role')).toBe('status')
  expect(api.calls).toContain(call)
  expect(document.activeElement).toBe(screen.getByRole('heading'))
  expect(refresh).toHaveBeenCalledOnce()
})

it('says what went wrong, and asks for the list again', async () => {
  shop().refuses('delete', '/api/v1/me/sessions/{id}', 'session_not_found', 404)
  render(<DeviceList devices={[LAPTOP, PHONE]} />)

  await userEvent.click(screen.getByRole('button', { name: 'Sign out Chrome on Android' }))

  expect((await screen.findByRole('alert')).textContent).toMatch(/signed out already/)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledOnce()
})
