// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { LimitForm } from './LimitForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const LIMIT = '/api/v1/admin/inventory/low-stock-limit'

async function type(text: string) {
  const field = screen.getByLabelText('Runs low at')
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save' }))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))

it('shows the limit that holds, and saves a new one with the version that it showed', async () => {
  const api = standInApi()
  api.answers('put', LIMIT, undefined)
  render(<LimitForm limit={{ units: 3, version: 7 }} />)
  expect(screen.getByLabelText<HTMLInputElement>('Runs low at').value).toBe('3')

  await type(' 5 ')
  await save()

  expect(
    (
      await screen.findByText('Saved. A version runs low when 5 or fewer can still be sold.')
    ).getAttribute('role'),
  ).toBe('status')
  expect(puts(api.calls)).toEqual([`PUT ${LIMIT}?version=7`])
  expect(api.sent).toEqual([{ units: 5 }])
  expect(refresh).toHaveBeenCalledOnce()
})

it.each([
  ['0', 'none', 0],
  ['1000', '1000 or fewer', 1000],
])('takes %s, the edge of what it takes', async (text, meaning, units) => {
  const api = standInApi()
  api.answers('put', LIMIT, undefined)
  render(<LimitForm limit={{ units: 3, version: 7 }} />)

  await type(text)
  await save()

  expect(
    await screen.findByText(`Saved. A version runs low when ${meaning} can still be sold.`),
  ).toBeTruthy()
  expect(api.sent).toEqual([{ units }])
})

it('takes away the news of a save when the next one fails', async () => {
  const api = standInApi()
  api.answers('put', LIMIT, undefined)
  render(<LimitForm limit={{ units: 3, version: 7 }} />)
  await type('5')
  await save()
  await screen.findByText(/^Saved\./)

  api.refuses('put', LIMIT, 'concurrent_update', 409)
  await type('6')
  await save()

  await screen.findByText(/Somebody changed this at the same time/)
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each(['', '-1', '1001', 'a few', '2.5'])(
  'refuses "%s" before it asks the shop',
  async (text) => {
    const api = standInApi()
    render(<LimitForm limit={{ units: 3, version: 7 }} />)

    await type(text)
    await save()

    expect(screen.getByLabelText('Runs low at').getAttribute('aria-invalid')).toBe('true')
    expect(document.activeElement).toBe(screen.getByLabelText('Runs low at'))
    expect(puts(api.calls)).toEqual([])
  },
)

it('keeps what was typed when another admin was faster, and says so', async () => {
  const api = standInApi()
  api.refuses('put', LIMIT, 'concurrent_update', 409)
  render(<LimitForm limit={{ units: 3, version: 7 }} />)

  await type('6')
  await save()

  expect(await screen.findByText(/Somebody changed this at the same time/)).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>('Runs low at').value).toBe('6')
  expect(refresh).not.toHaveBeenCalled()
})

it('shows the mistake that the shop found under the field', async () => {
  const api = standInApi()
  api.refuses('put', LIMIT, 'validation_failed', 400, [{ field: 'units', code: 'out_of_range' }])
  render(<LimitForm limit={{ units: 3, version: 7 }} />)

  await type('6')
  await save()

  await vi.waitFor(() =>
    expect(screen.getByLabelText('Runs low at').getAttribute('aria-invalid')).toBe('true'),
  )
  expect(refresh).not.toHaveBeenCalled()
})
