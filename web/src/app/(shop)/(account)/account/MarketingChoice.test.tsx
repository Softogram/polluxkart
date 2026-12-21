// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { MarketingChoice } from './MarketingChoice'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

afterEach(() => {
  cleanup()
  refresh.mockClear()
})

const CHOICE = '/api/v1/me/consents/marketing-emails'

it('asks for offers with one press, and says so', async () => {
  const api = standInApi()
  api.answers('put', CHOICE, undefined)
  render(<MarketingChoice given={false} since={null} />)
  expect(screen.getByText('You have not asked for offers and news by email.')).toBeDefined()

  await userEvent.click(screen.getByRole('button', { name: 'Send me offers and news by email' }))

  expect((await screen.findByText('Saved.')).getAttribute('role')).toBe('status')
  expect(api.calls.filter((call) => call.startsWith('PUT'))).toEqual([`PUT ${CHOICE}`])
  expect(api.sent).toEqual([{ given: true }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('stops them with one press, and names the day they asked', async () => {
  const api = standInApi()
  api.answers('put', CHOICE, undefined)
  render(<MarketingChoice given since="22 December 2026" />)
  expect(
    screen.getByText('You asked for offers and news by email on 22 December 2026.'),
  ).toBeDefined()

  await userEvent.click(screen.getByRole('button', { name: 'Stop offers and news by email' }))

  await screen.findByText('Saved.')
  expect(api.sent).toEqual([{ given: false }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('pushes neither answer: both buttons look the same', () => {
  standInApi()
  render(<MarketingChoice given={false} since={null} />)
  const yes = screen.getByRole('button').className
  cleanup()
  render(<MarketingChoice given since={null} />)
  const stop = screen.getByRole('button').className

  expect(yes).toBe(stop)
  expect(screen.queryByRole('checkbox')).toBeNull()
})

it('says no day for a stop, and takes away "Saved." when the next press fails', async () => {
  const api = standInApi()
  api.answers('put', CHOICE, undefined)
  render(<MarketingChoice given={false} since="20 December 2026" />)
  expect(screen.getByText('You have not asked for offers and news by email.')).toBeDefined()
  expect(screen.queryByText(/20 December/)).toBeNull()

  await userEvent.click(screen.getByRole('button', { name: 'Send me offers and news by email' }))
  await screen.findByText('Saved.')
  api.refuses('put', CHOICE, 'rate_limited', 429)
  await userEvent.click(screen.getByRole('button', { name: 'Send me offers and news by email' }))

  await screen.findByRole('alert')
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['rate_limited', 429, /That was a lot/],
  ['service_unavailable', 503, /./],
] as const)(
  'says in words why %s did not work, and keeps the choice as it was',
  async (code, status, words) => {
    const api = standInApi()
    api.refuses('put', CHOICE, code, status)
    render(<MarketingChoice given={false} since={null} />)

    await userEvent.click(screen.getByRole('button', { name: 'Send me offers and news by email' }))

    expect((await screen.findByRole('alert')).textContent).toMatch(words)
    expect(screen.getByText('You have not asked for offers and news by email.')).toBeDefined()
    expect(screen.getByRole('status').textContent).toBe('')
    expect(refresh).not.toHaveBeenCalled()
  },
)
