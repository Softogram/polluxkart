// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import NewsBarPage from './page'

// Row W7 of docs/design/test/issue-438-news-bar.md.
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/news-bar',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

const BAR = '/api/v1/admin/catalog/news-bar'

async function show(sentence: string | null) {
  const api = standInApi()
  api.answers('get', BAR, { sentence, version: 3 })
  render(await NewsBarPage())
  return api
}

const now = () => within(screen.getByRole('region', { name: 'The bar now' }))

it('shows the bar as shoppers see it, and offers to change it', async () => {
  const api = await show('No deliveries on 26 January.')

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('News bar')
  expect(now().getByRole('region', { name: 'News' }).textContent).toBe(
    'No deliveries on 26 January.',
  )
  const change = within(screen.getByRole('region', { name: 'Change the bar' }))
  expect(change.getByLabelText<HTMLTextAreaElement>('Sentence (optional)').value).toBe(
    'No deliveries on 26 January.',
  )
  expect(api.calls).toEqual([`GET ${BAR}`])
})

it('says that there is no bar, as a new shop has it', async () => {
  await show(null)

  expect(now().queryByRole('region')).toBeNull()
  expect(
    now().getByText('There is no bar. Save a sentence, and every page for shoppers shows it.'),
  ).toBeTruthy()
})

it('says what went wrong, with the reference, when the bar does not come', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', BAR, 'service_unavailable', 503)

  render(await NewsBarPage())

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByLabelText('Sentence (optional)')).toBeNull()
})
