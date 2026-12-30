// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { NewsBarForm } from './NewsBarForm'

// Rows W5 and W6 of docs/design/test/issue-438-news-bar.md.
const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const BAR = '/api/v1/admin/catalog/news-bar'
const HOLIDAY = 'No deliveries on 26 January.'

const field = () => screen.getByLabelText<HTMLTextAreaElement>('Sentence (optional)')
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save' }))
const said = () => screen.getByRole('status').textContent

it('writes the first sentence with the version that it showed', async () => {
  const api = standInApi()
  api.answers('put', BAR, undefined)
  render(<NewsBarForm bar={{ sentence: null, version: 3 }} />)
  expect(field().value).toBe('')

  await userEvent.type(field(), HOLIDAY)
  await save()

  await vi.waitFor(() => expect(said()).toBe('Saved. Every page for shoppers shows it.'))
  expect(api.calls.filter((call) => call.startsWith('PUT'))).toEqual([`PUT ${BAR}?version=3`])
  expect(api.sent).toEqual([{ sentence: HOLIDAY }])
  expect(refresh).toHaveBeenCalledOnce()
})

it.each(['', '   '])('takes the bar away when the field holds "%s"', async (left) => {
  const api = standInApi()
  api.answers('put', BAR, undefined)
  render(<NewsBarForm bar={{ sentence: HOLIDAY, version: 4 }} />)
  expect(field().value).toBe(HOLIDAY)

  await userEvent.clear(field())
  if (left) await userEvent.type(field(), left)
  await save()

  await vi.waitFor(() => expect(said()).toBe('Saved. There is no bar now.'))
  expect(api.sent).toEqual([{ sentence: null }])
})

it('shows the sentence as the shop keeps it once somebody saved', async () => {
  standInApi()
  const { rerender } = render(<NewsBarForm bar={{ sentence: null, version: 3 }} />)
  // A field that nobody touched follows by itself, and one that somebody typed into does not.
  await userEvent.type(field(), `  ${HOLIDAY}  `)

  rerender(<NewsBarForm bar={{ sentence: HOLIDAY, version: 4 }} />)

  expect(field().value).toBe(HOLIDAY)
})

it('keeps what was typed when another admin was faster, and says so', async () => {
  const api = standInApi()
  api.refuses('put', BAR, 'concurrent_update', 409)
  render(<NewsBarForm bar={{ sentence: null, version: 3 }} />)

  await userEvent.type(field(), HOLIDAY)
  await save()

  expect(await screen.findByText(/Somebody changed this at the same time/)).toBeTruthy()
  expect(field().value).toBe(HOLIDAY)
  expect(said()).toBe('')
  expect(refresh).not.toHaveBeenCalled()
})

it('puts a mistake that the shop found at the sentence', async () => {
  const api = standInApi()
  api.refuses('put', BAR, 'validation_failed', 400, [{ field: 'sentence', code: 'invalid_length' }])
  render(<NewsBarForm bar={{ sentence: HOLIDAY, version: 3 }} />)

  await save()

  await vi.waitFor(() => expect(field().getAttribute('aria-invalid')).toBe('true'))
  expect(document.activeElement).toBe(field())
  expect(refresh).not.toHaveBeenCalled()
})

it('takes no more letters than the shop does', () => {
  standInApi()
  render(<NewsBarForm bar={{ sentence: null, version: 3 }} />)

  const { components } = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: {
      schemas: { NewsBarAdminForm: { properties: { sentence: { maxLength: number } } } }
    }
  }
  const { maxLength } = components.schemas.NewsBarAdminForm.properties.sentence
  expect(field().maxLength).toBe(maxLength)
  expect(screen.getByText(new RegExp(`^At most ${maxLength} letters`))).toBeTruthy()
})
