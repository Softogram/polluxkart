// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { ASHA_WAITS, VIKRAM_PUBLISHED } from '@/test/reviews'
import type { AdminReview } from '../words'
import { DecideHere } from './DecideHere'
import LoadingReviews from './loading'
import ReviewsPage from './page'

const refresh = vi.hoisted(() => vi.fn())
const redirect = vi.hoisted(() =>
  vi.fn((to: string) => {
    throw new Error(`redirect to ${to}`)
  }),
)
vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  redirect,
  usePathname: () => '/admin/reviews',
  useRouter: () => ({ refresh }),
}))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const REVIEWS = '/api/v1/admin/reviews'
const QUEUE = `GET ${REVIEWS}?status=PENDING&sort=OLDEST&page=1&size=6`

function listOf(items: AdminReview[], totalItems = items.length) {
  return { items, page: 1, size: 6, totalItems, totalPages: Math.ceil(totalItems / 6) }
}

async function show(searchParams: Record<string, string> = {}) {
  render(
    await ReviewsPage({ params: Promise.resolve({}), searchParams: Promise.resolve(searchParams) }),
  )
}

const waiting = (id: string, title: string): AdminReview => ({ ...ASHA_WAITS, id, title })

// W2 of docs/design/test/issue-161-review-moderation.md, in look B (#428)
it('shows the review that waited longest whole, with the decision below it and the others beside it', async () => {
  const api = standInApi()
  api.answers(
    'get',
    REVIEWS,
    listOf([ASHA_WAITS, waiting('r-2', 'Quiet on the train'), waiting('r-3', 'Light enough')], 4),
  )

  await show()

  expect(api.calls).toEqual([QUEUE])
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Reviews')
  expect(
    screen.getByText('4 wait to be checked. The one that waited longest stands first.'),
  ).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Every review' }).getAttribute('href')).toBe(
    '/admin/reviews/every',
  )
  const whole = within(screen.getByRole('region', { name: 'The review' }))
  expect(whole.getByText('Samsung Galaxy A56')).toBeTruthy()
  expect(whole.getByRole('heading', { name: 'Stopped charging' })).toBeTruthy()
  expect(whole.getByText('1 star out of 5')).toBeTruthy()
  expect(whole.getByText('Shown as Asha, sent 26 December 2026 at 3:30 pm')).toBeTruthy()
  expect(
    whole.getByRole('link', { name: 'Everything about this review' }).getAttribute('href'),
  ).toBe(`/admin/reviews/${ASHA_WAITS.id}`)
  const decide = screen.getByRole('region', { name: 'Are the words all right?' })
  expect(decide.className).toContain('border-2 border-primary-dark')
  expect(
    within(decide).getByText(
      'Few stars, a complaint, or a bad word about the shop, the delivery or the price are not a reason. Publish those.',
    ),
  ).toBeTruthy()
  expect(
    within(
      within(decide).getByRole('group', { name: 'Or do not publish it, because it has or is:' }),
    )
      .getAllByRole('radio')
      .map((one) => one.closest('label')?.textContent),
  ).toEqual([
    'Abusive, hateful or obscene words',
    'Personal details, such as a phone number, an email or an address',
    'Not about this product',
    'Advertising, or a link',
  ])
  expect(screen.getByRole('heading', { level: 2, name: '3 more wait' })).toBeTruthy()
  const next = within(screen.getByRole('list', { name: '3 more wait' })).getAllByRole('listitem')
  expect(next.map((one) => one.textContent)).toEqual([
    'Quiet on the trainSamsung Galaxy A561 star out of 5',
    'Light enoughSamsung Galaxy A561 star out of 5',
  ])
  expect(within(next[0]!).getByRole('link').getAttribute('href')).toBe('/admin/reviews/r-2')
  expect(
    screen.getByRole('link', { name: 'See every review that waits' }).getAttribute('href'),
  ).toBe('/admin/reviews/every?status=PENDING')
})

it('publishes with the revision that it showed, and shows the next', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS]))
  api.answers('put', `${REVIEWS}/{id}/publication`, VIKRAM_PUBLISHED)
  await show()

  await userEvent.click(screen.getByRole('button', { name: 'Publish, and show the next' }))

  expect(
    await screen.findByText('Published. The next review that waits stands here now.'),
  ).toBeTruthy()
  expect(api.calls).toContain(`PUT ${REVIEWS}/${ASHA_WAITS.id}/publication`)
  expect(api.sent).toEqual([{ from: 'PENDING', revision: ASHA_WAITS.revision }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('asks for a reason before it does not publish, and sends the one chosen', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS]))
  api.answers('put', `${REVIEWS}/{id}/rejection`, VIKRAM_PUBLISHED)
  await show()

  await userEvent.click(screen.getByRole('button', { name: 'Do not publish' }))
  expect(screen.getByText('Please choose why.')).toBeTruthy()
  expect(api.calls).toEqual([QUEUE])

  await userEvent.click(screen.getByRole('radio', { name: 'Advertising, or a link' }))
  expect(screen.queryByText('Please choose why.')).toBeNull()
  await userEvent.click(screen.getByRole('button', { name: 'Do not publish' }))

  expect(
    await screen.findByText(
      'Not published. Its shopper reads why. The next review stands here now.',
    ),
  ).toBeTruthy()
  expect(api.sent).toEqual([
    { from: 'PENDING', revision: ASHA_WAITS.revision, reason: 'ADVERTISING' },
  ])
})

it('begins the next review without the reason chosen for the last one', async () => {
  standInApi()
  const { rerender } = render(<DecideHere review={ASHA_WAITS} />)
  await userEvent.click(screen.getByRole('radio', { name: 'Advertising, or a link' }))
  expect(
    screen.getByRole<HTMLInputElement>('radio', { name: 'Advertising, or a link' }).checked,
  ).toBe(true)

  // The queue loaded again, with the next review at its head.
  rerender(<DecideHere review={{ ...ASHA_WAITS, id: 'next' }} />)

  expect(screen.getAllByRole<HTMLInputElement>('radio').filter((choice) => choice.checked)).toEqual(
    [],
  )
})

it('says why a decision was refused, and loads the queue again when the words changed', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS]))
  api.refuses('put', `${REVIEWS}/{id}/publication`, 'review_changed', 409)
  await show()

  await userEvent.click(screen.getByRole('button', { name: 'Publish, and show the next' }))

  expect(await screen.findByRole('alert')).toBeTruthy()
  expect(refresh).toHaveBeenCalledOnce()
})

it('says that no other review waits beside the last one', async () => {
  standInApi().answers('get', REVIEWS, listOf([ASHA_WAITS]))

  await show()

  expect(screen.getByText('One waits to be checked.')).toBeTruthy()
  expect(screen.getByRole('heading', { level: 2, name: 'No other review waits' })).toBeTruthy()
  expect(screen.queryByRole('link', { name: 'See every review that waits' })).toBeNull()
})

// W3
it('shows what a shopper typed as letters, never as HTML', async () => {
  standInApi().answers(
    'get',
    REVIEWS,
    listOf([{ ...ASHA_WAITS, title: '<b>Bold</b>', text: '<script>window.ran = 1</script>' }]),
  )

  await show()

  expect(screen.getByRole('heading', { name: '<b>Bold</b>' })).toBeTruthy()
  expect(screen.getByText('<script>window.ran = 1</script>')).toBeTruthy()
  expect(document.querySelector('main b, main script')).toBeNull()
})

it('names a product that catalog no longer knows', async () => {
  standInApi().answers('get', REVIEWS, listOf([{ ...ASHA_WAITS, product: null }]))

  await show()

  expect(
    within(screen.getByRole('region', { name: 'The review' })).getByText('A product that is gone'),
  ).toBeTruthy()
})

// W1: the four states
it('says when no review waits, and leads to every review', async () => {
  standInApi().answers('get', REVIEWS, listOf([]))

  await show()

  expect(screen.getByRole('heading', { name: 'No review waits to be checked' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'See every review' }).getAttribute('href')).toBe(
    '/admin/reviews/every',
  )
  expect(screen.queryByRole('region', { name: 'Are the words all right?' })).toBeNull()
})

it('opens the list of every review for an old address with filters, so that no link breaks', async () => {
  const api = standInApi()

  await expect(show({ status: 'PENDING', sort: 'NEWEST' })).rejects.toThrow(
    'redirect to /admin/reviews/every?status=PENDING&sort=NEWEST',
  )
  expect(api.calls).toEqual([])
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', REVIEWS, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('region', { name: 'Are the words all right?' })).toBeNull()
})

it('shows boxes in the place of the review while it loads', () => {
  render(<LoadingReviews />)

  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the reviews')
})
