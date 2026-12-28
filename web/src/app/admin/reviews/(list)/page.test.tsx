// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { ASHA_WAITS, VIKRAM_PUBLISHED } from '@/test/reviews'
import type { AdminReview } from '../words'
import LoadingReviews from './loading'
import ReviewsPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/reviews',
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
    await ReviewsPage({
      params: Promise.resolve({}),
      searchParams: Promise.resolve(searchParams),
    }),
  )
}

const list = () => within(screen.getByRole('list', { name: 'Reviews' }))

// W2 of docs/design/test/issue-161-review-moderation.md
it('is the queue unless the address says otherwise, each review with what an admin needs', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS]))

  await show()

  expect(api.calls).toEqual([`GET ${REVIEWS}?status=PENDING&page=1`])
  expect(screen.getByText('One review, the oldest first')).toBeTruthy()
  const [row] = list().getAllByRole('listitem')
  const review = within(row!)
  expect(review.getByRole('link', { name: 'Stopped charging' }).getAttribute('href')).toBe(
    `/admin/reviews/${ASHA_WAITS.id}`,
  )
  expect(row!.textContent).toContain('Waiting to be checked')
  expect(row!.textContent).toContain('1 star out of 5')
  expect(row!.textContent).toContain('Samsung Galaxy A56 · Asha · sent 26 December 2026 at 3:30 pm')
  expect(review.getByRole('link', { name: 'Only this product' }).getAttribute('href')).toBe(
    `/admin/reviews?product=${ASHA_WAITS.productId}&status=ALL`,
  )
  const search = within(screen.getByRole('search'))
  expect(search.getByLabelText<HTMLSelectElement>('Status').value).toBe('PENDING')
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
  expect(list().getAllByRole('listitem')[0]!.textContent).toContain('Published')
  expect(screen.getByRole('link', { name: 'Previous page' }).getAttribute('href')).toBe(
    '/admin/reviews?sort=NEWEST&status=PUBLISHED',
  )
  expect(screen.getByRole('link', { name: 'Next page' }).getAttribute('href')).toBe(
    '/admin/reviews?page=3&sort=NEWEST&status=PUBLISHED',
  )
})

it('asks for every review without a status, and names the product of the filter', async () => {
  const api = standInApi()
  api.answers('get', REVIEWS, listOf([ASHA_WAITS, VIKRAM_PUBLISHED]))

  await show({ status: 'ALL', product: ASHA_WAITS.productId })

  expect(api.calls).toEqual([`GET ${REVIEWS}?product=${ASHA_WAITS.productId}&page=1`])
  expect(screen.getByText('The reviews of Samsung Galaxy A56')).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Show every product' }).getAttribute('href')).toBe(
    '/admin/reviews?status=ALL',
  )
  expect(list().queryByRole('link', { name: 'Only this product' })).toBeNull()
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

  expect(list().getByRole('link', { name: '<b>Bold</b>' })).toBeTruthy()
  expect(list().getByText('<script>window.ran = 1</script>')).toBeTruthy()
  expect(document.querySelector('main b, main script')).toBeNull()
})

it('names a product that catalog no longer knows', async () => {
  standInApi().answers('get', REVIEWS, listOf([{ ...ASHA_WAITS, product: null }]))

  await show()

  expect(list().getAllByRole('listitem')[0]!.textContent).toContain('A product that is gone · Asha')
})

// W1: the four states
it('says when no review waits, and leads to every review', async () => {
  standInApi().answers('get', REVIEWS, listOf([]))

  await show()

  expect(screen.getByRole('heading', { name: 'No review waits to be checked' })).toBeTruthy()
  expect(screen.getByRole('link', { name: 'See every review' }).getAttribute('href')).toBe(
    '/admin/reviews?status=ALL',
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
    'Take away Status: Not published': '/admin/reviews?sort=NEWEST',
    'Take away The newest first': '/admin/reviews?status=REJECTED',
    'Take away Page 2': '/admin/reviews?sort=NEWEST&status=REJECTED',
  })
  expect(screen.queryByRole('list', { name: 'Reviews' })).toBeNull()
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', REVIEWS, 'service_unavailable', 503)

  await show()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('list', { name: 'Reviews' })).toBeNull()
})

it('is not found for a filter that the API refuses', async () => {
  standInApi().refuses('get', REVIEWS, 'validation_failed', 400)

  await expect(show({ status: 'HIDDEN' })).rejects.toThrow('NEXT_HTTP_ERROR_FALLBACK;404')
})

it('shows boxes in the place of the list while it loads', () => {
  render(<LoadingReviews />)

  const loading = screen.getByRole('status')
  expect(loading.getAttribute('aria-busy')).toBe('true')
  expect(loading.textContent).toBe('Loading the reviews')
})
