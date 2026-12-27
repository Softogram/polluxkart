// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { openAnew } from '@/lib/open-anew'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { DeleteAccount } from './DeleteAccount'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))
vi.mock('@/lib/open-anew', () => ({ openAnew: vi.fn() }))

beforeEach(() => {
  refresh.mockClear()
  vi.mocked(openAnew).mockClear()
})
afterEach(cleanup)

const DELETION = '/api/v1/me/deletion'
const EMAIL = 'priya@example.com'
type Shown = Pick<Parameters<typeof DeleteAccount>[0], 'confirmWith' | 'orders'>

const page = ({ confirmWith, orders }: Shown) => (
  <DeleteAccount email={EMAIL} confirmWith={confirmWith} orders={orders}>
    <p>What goes and what stays</p>
  </DeleteAccount>
)
const show = (confirmWith: Shown['confirmWith'] = 'PASSWORD', orders: Shown['orders'] = []) =>
  render(page({ confirmWith, orders }))

const button = () => screen.getByRole('button', { name: 'Delete my account' })
const password = () => screen.getByLabelText<HTMLInputElement>('Your password')
const question = () => within(screen.getByRole('alertdialog'))
const deletions = (calls: readonly string[]) => calls.filter((call) => call === `POST ${DELETION}`)
const yes = () => userEvent.click(question().getByRole('button', { name: 'Yes, delete it' }))

// W1
it('asks for the password and once more, and only then deletes the account', async () => {
  const api = standInApi()
  api.answers('post', DELETION, undefined)
  show()

  await userEvent.type(password(), 'monsoon over Pune')
  await userEvent.click(button())

  const dialog = await screen.findByRole('alertdialog', { name: 'Delete your account for good?' })
  expect(dialog.textContent).toContain(
    `The account of ${EMAIL} is deleted at once, and nobody can bring it back.`,
  )
  expect(api.calls).toEqual([])

  await yes()

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith('/account/deleted'))
  expect(deletions(api.calls)).toHaveLength(1)
  expect(api.sent).toEqual([{ currentPassword: 'monsoon over Pune' }])
  expect(refresh).not.toHaveBeenCalled()
})

// W2
it('does nothing when the shopper goes back, and asks again at the next press', async () => {
  const api = standInApi()
  show()
  await userEvent.type(password(), 'monsoon over Pune')
  await userEvent.click(button())
  await screen.findByRole('alertdialog')

  await userEvent.click(question().getByRole('button', { name: 'Go back' }))

  await vi.waitFor(() => expect(button().getAttribute('aria-busy')).toBeNull())
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(password().value).toBe('monsoon over Pune')
  expect(api.calls).toEqual([])
  expect(openAnew).not.toHaveBeenCalled()

  await userEvent.click(button())
  expect(await screen.findByRole('alertdialog')).toBeDefined()
})

// W3
it('asks nothing without a password, and says that it is missing', async () => {
  const api = standInApi()
  show()

  await userEvent.click(button())

  expect(await screen.findByText('Please fill this in.')).toBeDefined()
  expect(document.activeElement).toBe(password())
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(api.calls).toEqual([])
})

// W4
it('shows a wrong password at its field, and stays', async () => {
  const api = standInApi()
  api.refuses('post', DELETION, 'wrong_current_password', 400)
  show()
  await userEvent.type(password(), 'not the one')
  await userEvent.click(button())
  await screen.findByRole('alertdialog')

  await yes()

  await screen.findByText('This is not your current password. Please try again.')
  expect(password().getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(password())
  expect(openAnew).not.toHaveBeenCalled()
})

// W5
it('asks an account without a password only whether it is meant, and sends none', async () => {
  const api = standInApi()
  api.answers('post', DELETION, undefined)
  show('NOTHING_MORE')
  expect(screen.queryByLabelText('Your password')).toBeNull()

  await userEvent.click(button())
  await screen.findByRole('alertdialog')
  await yes()

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledExactlyOnceWith('/account/deleted'))
  expect(api.sent).toEqual([{ currentPassword: null }])
})

// W6
it('leads to Google and back when the sign-in is too long ago', () => {
  standInApi()
  show('SIGN_IN_AGAIN')

  expect(screen.getByRole('link', { name: 'Sign in with Google' }).getAttribute('href')).toBe(
    '/api/v1/auth/google/start?next=%2Faccount%2Fdelete',
  )
  expect(screen.getByText(/First sign in with Google once more/).textContent).toContain(
    'where you have ten minutes',
  )
  expect(screen.queryByRole('button', { name: 'Delete my account' })).toBeNull()
})

// W7
it('names each order in the way with its page and what to do, instead of the form', () => {
  standInApi()
  show('PASSWORD', [
    { number: 'PK2612-00045', reason: 'MONEY_COMING_BACK' },
    { number: 'PK2612-00044', reason: 'COMING_BACK' },
    { number: 'PK2612-00043', reason: 'NOT_DELIVERED' },
    { number: 'PK2612-00042', reason: 'NOT_PAID' },
  ])

  const items = screen.getAllByRole('listitem')
  expect(items.map((item) => item.textContent)).toEqual([
    'Order PK2612-00045 has money on its way back to you. Wait until we have sent it.',
    'Order PK2612-00044 is on its way back to us. Wait until the return is finished.',
    'Order PK2612-00043 is not delivered yet. Wait until you have it, or cancel it on its page while that is still possible.',
    'Order PK2612-00042 waits for its payment. Pay it or cancel it on its page. If you do neither, it is soon cancelled by itself.',
  ])
  expect(
    items.map((item) => within(item).getByRole('link').getAttribute('href')?.split('/').at(-1)),
  ).toEqual(['PK2612-00045', 'PK2612-00044', 'PK2612-00043', 'PK2612-00042'])
  expect(screen.queryByRole('button', { name: 'Delete my account' })).toBeNull()
  // Before all the rest, because nothing else helps until they are finished.
  const heading = screen.getByRole('heading', { name: 'Finish these orders first' })
  expect(
    heading.compareDocumentPosition(screen.getByText('What goes and what stays')) &
      Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy()
  expect(document.activeElement).toBe(document.body)
})

// W8
it('looks again when an order began meanwhile, and leads the reader to it', async () => {
  const api = standInApi()
  api.refuses('post', DELETION, 'orders_not_finished', 409)
  const { rerender } = show()
  await userEvent.type(password(), 'monsoon over Pune')
  await userEvent.click(button())
  await screen.findByRole('alertdialog')

  await yes()

  await vi.waitFor(() => expect(refresh).toHaveBeenCalledOnce())
  expect((await screen.findByRole('alert')).textContent).toMatch(/is not finished yet/)

  rerender(
    page({
      confirmWith: 'PASSWORD',
      orders: [{ number: 'PK2612-00042', reason: 'NOT_DELIVERED' }],
    }),
  )

  expect(document.activeElement).toBe(
    screen.getByRole('heading', { name: 'Finish these orders first' }),
  )
  expect(screen.getByRole('alert').textContent).toMatch(/is not finished yet/)
  expect(openAnew).not.toHaveBeenCalled()
})

// W9
it.each([
  ['sign_in_again', 409, /sign in with Google once more/],
  ['wrong_current_password', 400, /not your current password/],
  ['unauthenticated', 401, /Please sign in/],
  ['account_deleted', 401, /was deleted/],
] as const)(
  'looks again after %s, and says it although no field asks for it',
  async (code, status, words) => {
    const api = standInApi()
    api.refuses('post', DELETION, code, status)
    show('NOTHING_MORE')
    await userEvent.click(button())
    await screen.findByRole('alertdialog')

    await yes()

    expect((await screen.findByRole('alert')).textContent).toMatch(words)
    expect(refresh).toHaveBeenCalledOnce()
    expect(openAnew).not.toHaveBeenCalled()
  },
)

// W10
it('says so when the server failed, and the same press works again', async () => {
  const api = standInApi()
  api.refuses('post', DELETION, 'service_unavailable', 503)
  show()
  await userEvent.type(password(), 'monsoon over Pune')
  await userEvent.click(button())
  await screen.findByRole('alertdialog')
  await yes()
  expect((await screen.findByRole('alert')).textContent).toMatch(/not available for a moment/)
  expect(refresh).not.toHaveBeenCalled()
  api.answers('post', DELETION, undefined)

  await userEvent.click(button())
  await screen.findByRole('alertdialog')
  await yes()

  await vi.waitFor(() => expect(openAnew).toHaveBeenCalledOnce())
  expect(deletions(api.calls)).toHaveLength(2)
})

// W11
it('leaves how long a password may be to the API, which allows the longest one', () => {
  standInApi()
  show()
  const description = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
    components: {
      schemas: Record<
        'AccountDeletionConfirmation' | 'RegistrationNewAccount',
        { properties: Record<string, { maxLength?: number }> }
      >
    }
  }
  const { AccountDeletionConfirmation: asked, RegistrationNewAccount: chosen } =
    description.components.schemas

  expect(asked.properties.currentPassword!.maxLength).toBe(chosen.properties.password!.maxLength)
  expect(password().maxLength).toBe(-1)
  expect(password().minLength).toBe(-1)
})
