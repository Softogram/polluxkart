// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Button } from '@/components/ui/Button'
import type { components } from '@/lib/api/schema'
import { SHOP_NAME } from '@/lib/shop'
import { standInApi } from '@/test/api'
import { DataExportButton } from './DataExportButton'

const EXPORT = '/api/v1/me/data-export'

/** At seven in the evening in London, which is already the next day in India. */
const FILE: components['schemas']['DataExport'] = {
  about: `A copy of the personal data that ${SHOP_NAME} keeps about you.`,
  madeAt: '2026-12-22T19:00:00Z',
  account: {
    accountNumber: '0190a1b2-0000-7000-8000-000000000001',
    email: 'priya@example.com',
    name: 'Priya Sharma',
    kind: 'shopper',
    open: true,
    joinedAt: '2026-12-01T10:00:00Z',
    signsInWithPassword: true,
    signsInWithGoogle: false,
    appForCodesSince: null,
  },
  addresses: [],
  devicesSignedIn: [],
  linksForANewPassword: [],
  agreements: [],
  earlierCopies: [],
  cart: null,
  wishlist: [],
  orders: [],
  payments: [],
  paymentMessages: [],
  refunds: [],
  invoices: [],
  shipments: [],
  history: [],
  emailsStopped: null,
  sharedWith: [],
  leftOut: [],
  explained: [],
}

/** What the browser was handed to save, and under which name. */
let saved: { name: string; address: string; file: Blob }[]
let revoked: string[]

beforeEach(() => {
  saved = []
  revoked = []
  const files = new Map<string, Blob>()
  vi.spyOn(URL, 'createObjectURL').mockImplementation((file) => {
    const address = `blob:shop/${files.size + 1}`
    files.set(address, file as Blob)
    return address
  })
  vi.spyOn(URL, 'revokeObjectURL').mockImplementation((address) => {
    revoked.push(address)
  })
  // jsdom cannot download, so the click only says what it would have saved.
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    saved.push({ name: this.download, address: this.href, file: files.get(this.href)! })
  })
})

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.useRealTimers()
})

it('saves the whole copy as one file named for the day in India, and says so', async () => {
  const api = standInApi()
  api.answers('post', EXPORT, FILE)
  render(<DataExportButton />)

  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))

  expect((await screen.findByText('Your copy is downloading.')).getAttribute('role')).toBe('status')
  expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([`POST ${EXPORT}`])
  expect(saved).toHaveLength(1)
  const copy = saved[0]!
  expect(copy.name).toBe(
    `${SHOP_NAME.toLowerCase().replaceAll(/[^a-z0-9]+/g, '-')}-my-data-2026-12-23.json`,
  )
  expect(copy.file.type).toBe('application/json')
  const text = await copy.file.text()
  expect(JSON.parse(text)).toEqual(FILE)
  // Two spaces, so that a person can read it in any text editor.
  expect(text).toContain('\n  "about": ')
  expect(document.querySelector('a[download]')).toBeNull()
})

it('lets the browser go of the file once the download has had time to start', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const api = standInApi()
  api.answers('post', EXPORT, FILE)
  render(<DataExportButton />)

  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))
  await screen.findByText('Your copy is downloading.')

  expect(revoked).toEqual([])
  vi.advanceTimersByTime(40_000)
  expect(revoked).toEqual([saved[0]!.address])
})

it('says that five a day is the most, and saves nothing', async () => {
  const api = standInApi()
  api.refuses('post', EXPORT, 'too_many_exports', 429)
  render(<DataExportButton />)

  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))

  expect((await screen.findByRole('alert')).textContent).toBe(
    'You have downloaded five copies of your data today, which is the most for one day. Please try again tomorrow.',
  )
  expect(saved).toEqual([])
  expect(screen.getByRole('status').textContent).toBe('')
})

it.each([
  ['unauthenticated', 401, /sign in/],
  ['service_unavailable', 503, /./],
] as const)('says in words why %s gave no copy', async (code, status, words) => {
  const api = standInApi()
  api.refuses('post', EXPORT, code, status)
  render(<DataExportButton />)

  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))

  expect((await screen.findByRole('alert')).textContent).toMatch(words)
  expect(saved).toEqual([])
})

it('takes away "Your copy is downloading." when the next press fails', async () => {
  const api = standInApi()
  api.answers('post', EXPORT, FILE)
  render(<DataExportButton />)
  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))
  await screen.findByText('Your copy is downloading.')
  api.refuses('post', EXPORT, 'too_many_exports', 429)

  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))

  await screen.findByRole('alert')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(saved).toHaveLength(1)
})

it('takes the refusal away when the next press works', async () => {
  const api = standInApi()
  api.refuses('post', EXPORT, 'service_unavailable', 503)
  render(<DataExportButton />)
  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))
  await screen.findByRole('alert')
  api.answers('post', EXPORT, FILE)

  await userEvent.click(screen.getByRole('button', { name: 'Download a copy of my data' }))

  await screen.findByText('Your copy is downloading.')
  expect(screen.queryByRole('alert')).toBeNull()
  expect(saved).toHaveLength(1)
})

it('is a quiet button, as the others of the account page, and not its main action', () => {
  standInApi()
  render(<Button kind="outline">Sign out</Button>)
  const quiet = screen.getByRole('button').className
  cleanup()
  render(<DataExportButton />)

  expect(screen.getByRole('button').className).toBe(quiet)
})

it('says what is in the copy, that we email, and how often it may be asked for', () => {
  standInApi()
  render(<DataExportButton />)

  expect(
    screen.getByText(
      `You can download a copy of everything that ${SHOP_NAME} keeps about you: your account, addresses, devices, cart, wishlist, orders, choices and the history of your account. We email you each time, and you can do it five times a day.`,
    ),
  ).toBeDefined()
})
