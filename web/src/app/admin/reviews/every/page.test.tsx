// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { ASHA_WAITS, VIKRAM_PUBLISHED } from '@/test/reviews'
import type { AdminReview } from '../words'
import LoadingEveryReview from './loading'
import EveryReviewPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/reviews/every',
  useRouter: () => ({}),
}))

afterEach(cleanup)

const REVIEWS = '/api/v1/admin/reviews'

function listOf(
  items: AdminReview[],
  { page = 1, totalItems = items.length, totalPages = 1 } = {},
) {
  return { items, page, size: 20, totalItems, totalPages }
}

async function show(searchParams: Record<string, string> = {}) {
  render(
    await EveryReviewPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(searchParams),
    }),
  )
}

// By its name, which the browser tests find it by too.
const table = () => within(screen.getByRole('table', { name: 'Reviews' }))
const rows = () => table().getAllByRole('row').slice(1)
const cards = () => within(screen.getByRole('list', { name: 'Reviews' })).getAllByRole('listitem')

// W2 of docs/design/test/issue-161-review-moderation.md
it('shows every review in a table, the oldest first, each with what an admin needs', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS]))

  await show()

  expect(api.calls).toEqual([`GET ${REVIEWS}?page=1`])
  expect(screen.getByRole('navigation', { name: 'Where you are' }).textContent).toBe(
    'ReviewsEvery review',
  )
  expect(screen.getByText('One review, the oldest first')).toBeTruthy()
  expect(
    table()
      .getAllByRole('columnheader')
      .map((head) => head.textContent),
  ).toEqual(['Review', 'Product', 'Sent', 'Status', 'Open'])
  const [row] = rows()
  const cells = within(row!).getAllByRole('cell')
  expect(cells[0]!.textContent).toContain('Stopped charging')
  expect(cells[0]!.textContent).toContain('1 star out of 5')
  expect(cells[1]!.textContent).toBe('Samsung Galaxy A56Only this product')
  expect(cells[2]!.textContent).toBe('26 December 2026 at 3:30 pmby Asha')
  expect(cells[3]!.textContent).toBe('Waiting to be checked')
  expect(
    within(row!).getByRole('link', { name: 'Open Stopped charging' }).getAttribute('href'),
  ).toBe(`/admin/reviews/${ASHA_WAITS.id}`)
  expect(within(row!).getByRole('link', { name: 'Only this product' }).getAttribute('href')).toBe(
    `/admin/reviews/every?product=${ASHA_WAITS.productId}`,
  )
  expect(cards()[0]!.textContent).toContain(
    'Samsung Galaxy A56 · Asha · sent 26 December 2026 at 3:30 pm',
  )
  const search = within(screen.getByRole('search'))
  expect(search.getByLabelText<HTMLSelectElement>('Status').value).toBe('ALL')
  expect(search.getByLabelText<HTMLSelectElement>('Order').value).toBe('OLDEST')
})

it('asks for what the address says, and keeps it in the fields and the pages', async () => {
  const api = standInApi()
  api.answers(
    'get',
    REVIEWS,
    listOf([VIKRAM_PUBLISHED], { page: 2, totalItems: 41, totalPages: 3 }),
  )

  await show({ status: 'PUBLISHED', sort: 'NEWEST', page: '2', utm_source: 'x' })

  expect(api.calls).toEqual([`GET ${REVIEWS}?status=PUBLISHED&sort=NEWEST&page=2`])
  const search = within(screen.getByRole('search'))
  expect(search.getByLabelText<HTMLSelectElement>('Status').value).toBe('PUBLISHED')
  expect(search.getByLabelText<HTMLSelectElement>('Order').value).toBe('NEWEST')
  expect(screen.getByText('41 reviews, the newest first')).toBeTruthy()
  expect(within(rows()[0]!).getAllByRole('cell')[3]!.textContent).toBe('Published')
  expect(screen.getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    '/admin/reviews/every?sort=NEWEST&status=PUBLISHED',
  )
  expect(screen.getByRole('link', { name: 'Next page' }).getAttribute('href')).toBe(
    '/admin/reviews/every?page=3&sort=NEWEST&status=PUBLISHED',
  )
})

it('shows the reviews that wait as a list too, when the status says so', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS]))

  await show({ status: 'PENDING' })

  expect(api.calls).toEqual([`GET ${REVIEWS}?status=PENDING&page=1`])
  expect(rows()).toHaveLength(1)
})

it('names the product of the filter, and leads back to every product', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS, VIKRAM_PUBLISHED]))

  await show({ product: ASHA_WAITS.productId })

  expect(api.calls).toEqual([`GET ${REVIEWS}?product=${ASHA_WAITS.productId}&page=1`])
  expect(screen.getByText('The reviews of Samsung Galaxy A56')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Show every product' }).getAttribute('href')).toBe(
    '/admin/reviews/every',
  )
  expect(table().queryByRole('link', { name: 'Only this product' })).toBeNull()
  const kept = screen.getByRole('search').querySelector<HTMLInputElement>('input[type=hidden]')
  expect([kept?.name, kept?.value]).toEqual(['product', ASHA_WAITS.productId])
})

// W3
it('shows what a shopper typed as letters, never as HTML', async () => {
  standInApi().answers(
    'get',
    REVIEWS,
    listOf([{ ...ASHA_WAITS, title: '<b>Bold</b>', text: '<script>window.ran = 1</script>' }]),
  )

  await show()

  const review = within(rows()[0]!).getAllByRole('cell')[0]!
  expect(review.textContent).toContain('<b>Bold</b>')
  expect(review.textContent).toContain('<script>window.ran = 1</script>')
  expect(document.querySelector('main b, main script')).toBeNull()
})

it('names a product that catalog no longer knows', async () => {
  standInApi().answers('get', REVIEWS, listOf([{ ...ASHA_WAITS, product: null }]))

  await show()

  expect(cards()[0]!.textContent).toContain('A product that is gone · Asha')
})

// W1: the four states
it('says when there is no review at all, and leads to the reviews that wait', async () => {
  standInApi().answers('get', REVIEWS, listOf([]))

  await show()

  expect(screen.getByRole('heading', { name: 'No review yet' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'To the reviews that wait' }).getAttribute('href')).toBe(
    '/admin/reviews',
  )
  expect(screen.queryByRole('search')).toBeNull()
})

it('names the filters that leave nothing, and takes away one at a time', async () => {
  standInApi().answers('get', REVIEWS, listOf([]))

  await show({ status: 'REJECTED', sort: 'NEWEST', page: '2' })

  expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
  const links = Object.fromEntries(
    screen
      .getAllByRole('link', { name: /^Take away/ })
      .map((link) => [link.getAttribute('aria-label')!, link.getAttribute('href')]),
  )
  // Another filter begins at the first page.
  expect(links).toEqual({
    'Take away Status: Not published': '/admin/reviews/every?sort=NEWEST',
    'Take away The newest first': '/admin/reviews/every?status=REJECTED',
    'Take away Page 2': '/admin/reviews/every?sort=NEWEST&status=REJECTED',
  })
  expect(screen.queryByRole('table')).toBeNull()
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', REVIEWS, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('table')).toBeNull()
})

it('is not found for a filter that the API refuses', async () => {
  standInApi().refuses('get', REVIEWS, 'validation_failed', 400)

  await expect(show({ status: 'HIDDEN' })).rejects.toThrow('NEXT_HTTP_ERROR_FALLBACK;404')
})

it('says "Every review" while the reviews load, with boxes in their place', () => {
  render(<LoadingEveryReview />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Every review')
  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the reviews')
})
