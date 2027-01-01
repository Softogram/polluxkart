// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { ASHA_REJECTED, ASHA_WAITS, VIKRAM_PUBLISHED } from '@/test/reviews'
import ReviewPage from './page'

vi.mock('next/headers', () => ({ headers: () => Promise.resolve(new Headers()) }))
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  usePathname: () => '/admin/reviews/r1',
  useRouter: () => ({ refresh: vi.fn() }),
}))

afterEach(cleanup)

const REVIEW = '/api/v1/admin/reviews/{id}'
const NAMES = '/api/v1/admin/users/names'

const open = async () =>
  render(
    await ReviewPage({
      params: Promise.resolve({ id: ASHA_WAITS.id }),
      searchParams: Promise.resolve({}),
    }),
  )

/** Each term with what stands beside it. */
function details(): Record<string, string> {
  return Object.fromEntries(
    screen
      .getAllByRole('term')
      .map((term) => [term.textContent, term.nextElementSibling?.textContent ?? '']),
  )
}

// W2 of docs/design/test/issue-161-review-moderation.md
it('shows a waiting review whole, as letters, with the buttons to decide', async () => {
  const api = standInApi()
  api.answers('get', REVIEW, ASHA_WAITS)

  await open()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Review of Samsung Galaxy A56')
  expect(screen.getByText('Waiting to be checked')).toBeTruthy()
  const review = screen.getByRole('article', { name: 'Stopped charging' })
  expect(review.textContent).toContain('1 star out of 5')
  // The line break stays, and nothing of the text is cut.
  expect(review.querySelector('p.whitespace-pre-line')?.textContent).toBe(ASHA_WAITS.text)
  expect(details()).toEqual({
    'Shown as': 'Asha',
    'Version bought': 'Black, 128 GB',
    Written: '20 December 2026 at 3:05 pm',
    'Last changed': '26 December 2026 at 3:30 pm',
    Product: 'Its page in the shopIts page in adminIts reviews',
  })
  expect(screen.getByRole('link', { name: 'Its page in the shop' }).getAttribute('href')).toBe(
    '/p/samsung-galaxy-a56',
  )
  expect(screen.getByRole('link', { name: 'Its page in admin' }).getAttribute('href')).toBe(
    `/admin/products/${ASHA_WAITS.productId}`,
  )
  expect(screen.getByRole('link', { name: 'Its reviews' }).getAttribute('href')).toBe(
    `/admin/reviews/every?product=${ASHA_WAITS.productId}`,
  )
  // Look B of #428: the way back, and the details beside the review.
  expect(screen.getByRole('navigation', { name: 'Where you are' }).textContent).toBe(
    'ReviewsEvery reviewReview of Samsung Galaxy A56',
  )
  expect(screen.getByRole('region', { name: 'About it' }).querySelectorAll('dt')).toHaveLength(5)
  expect(screen.getByRole('button', { name: 'Publish' })).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Do not publish' })).toBeTruthy()
  // Nobody decided yet, so nobody is named.
  expect(api.calls).toEqual([`GET /api/v1/admin/reviews/${ASHA_WAITS.id}`])
})

// W3
it('never runs what a shopper typed', async () => {
  standInApi().answers('get', REVIEW, {
    ...ASHA_WAITS,
    title: '<img src=x onerror="window.ran = 1">',
    text: '<script>window.ran = 1</script>',
    shownAs: '<b>Asha</b>',
  })

  await open()

  expect(screen.getByRole('heading', { name: '<img src=x onerror="window.ran = 1">' })).toBeTruthy()
  expect(screen.getByText('<script>window.ran = 1</script>')).toBeTruthy()
  expect(details()['Shown as']).toBe('<b>Asha</b>')
  expect(document.querySelector('main img, main script, main b')).toBeNull()
})

// W7
it('names who decided, when and why', async () => {
  const api = standInApi()
  api.answers('get', REVIEW, ASHA_REJECTED)
  api.answers('get', NAMES, { items: [{ id: 'ravi', name: 'Ravi' }] })

  await open()

  expect(screen.getByText('Not published', { selector: 'span' })).toBeTruthy()
  expect(
    screen.getByText(
      'Not published by Ravi, 27 December 2026 at 3:30 pm, because it has personal details, such as a phone number, an email or an address.',
    ),
  ).toBeTruthy()
  expect(api.calls).toContain(`GET ${NAMES}?id=ravi`)
  expect(screen.getByRole('button', { name: 'Publish' })).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Change the reason' })).toBeTruthy()
})

it('says so when the admin who decided has no account any more', async () => {
  const api = standInApi()
  api.answers('get', REVIEW, VIKRAM_PUBLISHED)
  api.answers('get', NAMES, { items: [] })

  await open()

  expect(
    screen.getByText(
      'Published by an admin whose account was deleted, 19 December 2026 at 2:30 pm.',
    ),
  ).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Publish' })).toBeNull()
  expect(screen.getByRole('button', { name: 'Take down' })).toBeTruthy()
})

it('says when catalog no longer knows the product, and that the version was the only one', async () => {
  standInApi().answers('get', REVIEW, { ...ASHA_WAITS, product: null, version: '' })

  await open()

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe(
    'Review of A product that is gone',
  )
  expect(details()).toMatchObject({
    'Version bought': 'The only version',
    Product: 'Catalog no longer knows it.',
  })
})

it('is not found when the review is gone', async () => {
  standInApi().refuses('get', REVIEW, 'review_not_found', 404)

  await expect(open()).rejects.toThrow('NEXT_HTTP_ERROR_FALLBACK;404')
})

it('says what went wrong, with the reference', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('get', REVIEW, 'service_unavailable', 503)

  await open()

  expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  expect(screen.getByText(/request-1/)).toBeTruthy()
  expect(screen.queryByRole('article')).toBeNull()
})
