// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { NameForm } from './NameForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

afterEach(cleanup)

const save = () => userEvent.click(screen.getByRole('button', { name: 'Save your name' }))

it('saves the name and says so, and a later mistake takes that away', async () => {
  const api = standInApi()
  api.answers('put', '/api/v1/me/name', undefined)
  api.answers('get', '/api/v1/auth/session', { signedIn: true, name: 'Priya Sharma' })
  render(<NameForm name="Priya" />)
  const field = screen.getByLabelText<HTMLInputElement>('Your name (optional)')
  expect(field.value).toBe('Priya')

  await userEvent.type(field, ' Sharma')
  await save()

  expect((await screen.findByText('Saved.')).getAttribute('role')).toBe('status')
  expect(api.sent).toEqual([{ name: 'Priya Sharma' }])
  expect(refresh).toHaveBeenCalledOnce()
  // For the header, which shows the name.
  await vi.waitFor(() => expect(api.calls.at(-1)).toBe('GET /api/v1/auth/session'))

  api.refuses('put', '/api/v1/me/name', 'validation_failed', 400, [
    { field: 'name', code: 'invalid_length' },
  ])
  await save()

  await vi.waitFor(() => expect(field.getAttribute('aria-invalid')).toBe('true'))
  expect(screen.getByRole('status').textContent).toBe('')
})
