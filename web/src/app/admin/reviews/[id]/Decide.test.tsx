// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { ASHA_REJECTED, ASHA_WAITS, VIKRAM_PUBLISHED } from '@/test/reviews'
import type { AdminReview } from '../words'
import { Decide } from './Decide'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

const PUBLICATION = '/api/v1/admin/reviews/{id}/publication'
const REJECTION = '/api/v1/admin/reviews/{id}/rejection'

const show = (review: AdminReview = ASHA_WAITS) => render(<Decide review={review} />)
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const dialog = () => within(screen.getByRole('alertdialog'))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))

// W4 of docs/design/test/issue-161-review-moderation.md
it('publishes a waiting review at once, with the status and revision that the page showed', async () => {
  const api = standInApi()
  api.answers('put', PUBLICATION, { ...ASHA_WAITS, status: 'PUBLISHED' })
  show()

  await press('Publish')

  expect(await screen.findByText("Published. It stands on the product's page now.")).toBeTruthy()
  expect(screen.getByRole('status').textContent).toBe(
    "Published. It stands on the product's page now.",
  )
  expect(puts(api.calls)).toEqual([`PUT /api/v1/admin/reviews/${ASHA_WAITS.id}/publication`])
  expect(api.sent).toEqual([{ from: 'PENDING', revision: 2 }])
  expect(refresh).toHaveBeenCalledOnce()
})

// W5
it('asks why before it does not publish, and names what is never a reason', async () => {
  const api = standInApi()
  api.answers('put', REJECTION, ASHA_REJECTED)
  show()

  await press('Do not publish')

  const asked = screen.getByRole('alertdialog', { name: 'Do not publish this review?' })
  expect(asked.textContent).toContain(
    'Nobody but its shopper sees it. They read the reason beside it, and can change it.',
  )
  expect(asked.textContent).toContain(
    'Few stars, a complaint, or a bad word about the shop, the delivery or the price are not a reason. Publish those.',
  )
  expect(
    dialog()
      .getAllByRole('option')
      .map((option) => option.textContent),
  ).toEqual([
    'Choose why',
    'Abusive, hateful or obscene words',
    'Personal details, such as a phone number, an email or an address',
    'Not about this product',
    'Advertising, or a link',
  ])

  // Nothing is sent without a reason.
  await userEvent.click(dialog().getByRole('button', { name: 'Do not publish' }))
  expect(dialog().getByText('Please choose why.')).toBeTruthy()
  expect(puts(api.calls)).toEqual([])

  await userEvent.selectOptions(dialog().getByLabelText('Why'), 'PERSONAL_DETAILS')
  await userEvent.click(dialog().getByRole('button', { name: 'Do not publish' }))

  expect(await screen.findByText('Not published. Its shopper reads why.')).toBeTruthy()
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(puts(api.calls)).toEqual([`PUT /api/v1/admin/reviews/${ASHA_WAITS.id}/rejection`])
  expect(api.sent).toEqual([{ from: 'PENDING', revision: 2, reason: 'PERSONAL_DETAILS' }])
  expect(refresh).toHaveBeenCalledOnce()
})

// W6
it('takes a published review down, saying that it leaves the page at once', async () => {
  const api = standInApi()
  api.answers('put', REJECTION, { ...VIKRAM_PUBLISHED, status: 'REJECTED' })
  show(VIKRAM_PUBLISHED)

  expect(screen.queryByRole('button', { name: 'Publish' })).toBeNull()
  await press('Take down')

  const asked = screen.getByRole('alertdialog', { name: 'Take this review down?' })
  expect(asked.textContent).toContain(
    "It leaves the product's page at once, and no longer counts in its stars. Its shopper reads the reason.",
  )
  await userEvent.selectOptions(dialog().getByLabelText('Why'), 'ABUSIVE')
  await userEvent.click(dialog().getByRole('button', { name: 'Take it down' }))

  expect(await screen.findByText("Taken down. It left the product's page.")).toBeTruthy()
  expect(api.sent).toEqual([{ from: 'PUBLISHED', revision: 1, reason: 'ABUSIVE' }])
})

// W7
it('publishes a review that was not published after all, or changes its reason', async () => {
  const api = standInApi()
  api.answers('put', REJECTION, { ...ASHA_REJECTED, rejectionReason: 'ADVERTISING' })
  api.answers('put', PUBLICATION, { ...ASHA_REJECTED, status: 'PUBLISHED' })
  show(ASHA_REJECTED)

  await press('Change the reason')
  // The reason that it has is not offered again.
  expect(
    dialog()
      .getAllByRole('option')
      .map((option) => option.getAttribute('value')),
  ).toEqual(['', 'ABUSIVE', 'NOT_ABOUT_THE_PRODUCT', 'ADVERTISING'])
  await userEvent.selectOptions(dialog().getByLabelText('Why'), 'ADVERTISING')
  await userEvent.click(dialog().getByRole('button', { name: 'Save the reason' }))
  expect(await screen.findByText('The reason is changed.')).toBeTruthy()

  await press('Publish')

  expect(await screen.findByText("Published. It stands on the product's page now.")).toBeTruthy()
  expect(api.sent).toEqual([
    { from: 'REJECTED', revision: 2, reason: 'ADVERTISING' },
    { from: 'REJECTED', revision: 2 },
  ])
})

// W8
it.each([
  [
    'review_changed',
    'The shopper changed this review while you read it. Please read it again before you decide.',
  ],
  [
    'review_decided',
    'Another admin decided about this review a moment ago. The page shows what they decided.',
  ],
  ['review_not_found', 'This review does not exist any more. Please load this page again.'],
] as const)('says why the API refused (%s), and loads the review again', async (code, words) => {
  standInApi().refuses('put', PUBLICATION, code, code === 'review_not_found' ? 404 : 409)
  show()

  await press('Publish')

  expect((await screen.findByRole('alert')).textContent).toContain(words)
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledOnce()
})

it('keeps the dialog open, with what went wrong, when the API did not answer', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  standInApi().refuses('put', REJECTION, 'service_unavailable', 503)
  show()

  await press('Do not publish')
  await userEvent.selectOptions(dialog().getByLabelText('Why'), 'ADVERTISING')
  await userEvent.click(dialog().getByRole('button', { name: 'Do not publish' }))

  expect(await dialog().findByRole('alert')).toBeTruthy()
  expect(refresh).not.toHaveBeenCalled()
})
