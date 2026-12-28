// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import '@/test/dialog'
import { askWhoIsHere } from '@/lib/visitor'
import { standInApi } from '@/test/api'
import { GALAXY } from '@/test/product'
import { WAITING } from '@/test/reviews'
import { MyReview } from './MyReview'
import { MOST } from './ReviewForm'

const SESSION = '/api/v1/auth/session'
const MINE = '/api/v1/reviews/mine/{product}'
const product = GALAXY.id

let api: ReturnType<typeof standInApi>

beforeEach(() => {
  api = standInApi()
  window.history.replaceState({}, '', '/p/samsung-galaxy-a56?spec=colour%3ABlack')
})
afterEach(cleanup)

async function signedIn(name = 'Priya Sharma') {
  api.answers('get', SESSION, { signedIn: true, name })
  await act(() => askWhoIsHere())
}

const field = (name: string) => screen.getByRole('textbox', { name })
const star = (name: string) => screen.getByRole('radio', { name })
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
/** Presses a button that comes once the browser knows the shopper's review. */
const opened = async (name: string) => userEvent.click(await screen.findByRole('button', { name }))

async function fill(stars: string, title: string, text: string) {
  await userEvent.click(star(stars))
  await userEvent.clear(field('Title'))
  await userEvent.type(field('Title'), title)
  await userEvent.clear(field('Your review'))
  await userEvent.type(field('Your review'), text)
}

// W6
describe('who may not write one', () => {
  it('is a stranger, who is led to sign in and back', async () => {
    api.answers('get', SESSION, { signedIn: false, name: null })
    await act(() => askWhoIsHere())

    const { container } = render(<MyReview product={product} />)

    expect(container.textContent).toBe('Bought this here? Sign in to write a review.')
    expect(
      screen.getByRole('link', { name: 'Sign in to write a review' }).getAttribute('href'),
    ).toBe(`/login?next=${encodeURIComponent('/p/samsung-galaxy-a56?spec=colour%3ABlack')}`)
    expect(api.calls).toEqual([`GET ${SESSION}`])
  })

  it('is a shopper who did not receive the product', async () => {
    await signedIn()
    api.answers('get', MINE, { reviewer: true, received: false, review: null })

    render(<MyReview product={product} />)

    expect(
      await screen.findByText('Only shoppers who received this product can review it.'),
    ).toBeDefined()
    expect(screen.queryByRole('button', { name: 'Write a review' })).toBeNull()
    expect(api.calls).toContain(`GET /api/v1/reviews/mine/${product}`)
  })

  it('is an admin', async () => {
    await signedIn('Ramesh')
    api.answers('get', MINE, { reviewer: false, received: false, review: null })

    const { container } = render(<MyReview product={product} />)

    expect(
      await screen.findByText("Only shoppers write reviews. The shop's own accounts write none."),
    ).toBeDefined()
    expect(container.querySelector('form, button')).toBeNull()
  })

  it('is nobody yet while nobody knows who is here', async () => {
    api.refuses('get', SESSION, 'internal_error', 500)
    await act(() => askWhoIsHere())

    const { container } = render(<MyReview product={product} />)

    expect(container.textContent).toBe('')
  })
})

// W7
describe('a shopper who received it', () => {
  beforeEach(async () => {
    await signedIn()
    api.answers('get', MINE, { reviewer: true, received: true, review: null })
  })

  it('writes a review, which waits to be checked', async () => {
    api.answers('post', MINE, WAITING)
    render(<MyReview product={product} />)

    await opened('Write a review')

    expect(screen.getAllByRole('radio').map((radio) => radio.parentElement!.textContent)).toEqual([
      '1 star',
      '2 stars',
      '3 stars',
      '4 stars',
      '5 stars',
    ])
    expect((field('Shown as') as HTMLInputElement).value).toBe('Priya')
    // W11 of docs/design/test/issue-161-review-moderation.md: the rules, before anything is written.
    expect(
      screen.getByText(/^Every review is read before it is published, good or bad\./).textContent,
    ).toBe(
      'Every review is read before it is published, good or bad. A review is not published only when it has abusive words, personal details, advertising or a link, or when it is not about this product.',
    )
    await fill('4 stars', 'Bright screen', 'Bright screen.{Enter}Good battery.')
    await press('Send the review')

    expect(await screen.findByText(/^Waiting to be checked\./)).toBeDefined()
    expect(screen.getByRole('status').textContent).toBe('Thank you. Your review is saved.')
    expect(api.sent.at(-1)).toEqual({
      rating: 4,
      title: 'Bright screen',
      text: 'Bright screen.\nGood battery.',
      shownAs: 'Priya',
    })
    expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Your review' }))
  })

  it('sends nothing without stars, and leads to them', async () => {
    render(<MyReview product={product} />)
    await opened('Write a review')
    await userEvent.type(field('Title'), 'Good')
    await userEvent.type(field('Your review'), 'Good.')

    await press('Send the review')

    expect(screen.getByRole('group', { name: 'Your rating' }).textContent).toContain(
      'Please fill this in.',
    )
    expect(document.activeElement).toBe(star('1 star'))
    expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([])
  })

  it('reads each mistake of the API under its field', async () => {
    api.refuses('post', MINE, 'validation_failed', 400, [
      { field: 'title', code: 'invalid_length' },
      { field: 'rating', code: 'out_of_range' },
    ])
    render(<MyReview product={product} />)
    await opened('Write a review')
    await fill('5 stars', 'Great', 'Great.')

    await press('Send the review')

    expect(await screen.findByText('This is too short or too long.')).toBeDefined()
    expect(field('Title').getAttribute('aria-invalid')).toBe('true')
    expect(screen.getByRole('group', { name: 'Your rating' }).textContent).toContain(
      'This is too small or too large.',
    )
  })

  it.each([
    ['not_received', 409, 'Only a shopper who received this product can review it.'],
    ['already_reviewed', 409, 'You have reviewed this product already.'],
  ] as const)('reads a refusal of %s above the form', async (code, status, words) => {
    api.refuses('post', MINE, code, status)
    render(<MyReview product={product} />)
    await opened('Write a review')
    await fill('5 stars', 'Great', 'Great.')

    await press('Send the review')

    expect((await screen.findByRole('alert')).textContent).toContain(words)
  })

  it('takes as many letters as the API', async () => {
    const description = JSON.parse(readFileSync('../api/openapi/openapi.json', 'utf8')) as {
      components: {
        schemas: { MyReviewForm: { properties: Record<string, { maxLength?: number }> } }
      }
    }
    const { properties } = description.components.schemas.MyReviewForm
    render(<MyReview product={product} />)
    await opened('Write a review')

    expect(MOST).toEqual({
      title: properties.title!.maxLength,
      text: properties.text!.maxLength,
      shownAs: properties.shownAs!.maxLength,
    })
    expect((field('Title') as HTMLInputElement).maxLength).toBe(MOST.title)
    expect((field('Your review') as HTMLTextAreaElement).maxLength).toBe(MOST.text)
    expect((field('Shown as') as HTMLInputElement).maxLength).toBe(MOST.shownAs)
  })
})

// W8
describe('their own review', () => {
  beforeEach(async () => {
    await signedIn()
    api.answers('get', MINE, { reviewer: true, received: true, review: WAITING })
  })

  it('shows with its status, and changes', async () => {
    api.answers('put', MINE, { ...WAITING, title: 'Bright screen, good battery' })
    render(<MyReview product={product} />)

    expect(await screen.findByText(/^Waiting to be checked\./)).toBeDefined()
    expect(screen.getByText('Bright screen')).toBeDefined()
    expect(screen.getByText('Shown as Priya')).toBeDefined()
    await press('Change')

    expect((star('4 stars') as HTMLInputElement).checked).toBe(true)
    expect((field('Title') as HTMLInputElement).value).toBe('Bright screen')
    expect((field('Your review') as HTMLTextAreaElement).value).toBe(WAITING.text)
    await userEvent.type(field('Title'), ', good battery')
    await press('Save the change')

    expect(await screen.findByText('Bright screen, good battery')).toBeDefined()
    expect(api.calls).toContain(`PUT /api/v1/reviews/mine/${product}`)
    expect(api.sent.at(-1)).toMatchObject({ rating: 4, title: 'Bright screen, good battery' })
  })

  // W10 of docs/design/test/issue-161-review-moderation.md: the reason, in the shopper's words.
  it.each([
    ['PUBLISHED', null, 'Published. Everybody can read it on this page.'],
    [
      'REJECTED',
      'PERSONAL_DETAILS',
      'Not published. The shop did not publish it, because it has personal details, such as a phone number, an email or an address. If you change it, it is checked again.',
    ],
    [
      'REJECTED',
      'NOT_ABOUT_THE_PRODUCT',
      'Not published. The shop did not publish it, because it is not about this product. If you change it, it is checked again.',
    ],
  ] as const)('says what %s means, and why (%s)', async (status, rejectionReason, words) => {
    api.answers('get', MINE, {
      reviewer: true,
      received: true,
      review: {
        ...WAITING,
        status,
        rejectionReason,
        publishedAt: status === 'PUBLISHED' ? WAITING.writtenAt : null,
      },
    })
    render(<MyReview product={product} />)

    expect((await screen.findByText(/^(Published|Not published)\./)).textContent).toBe(words)
  })

  it('is deleted after one more question, and can be written again', async () => {
    api.answers('delete', MINE, undefined)
    render(<MyReview product={product} />)
    await opened('Delete')

    const dialog = screen.getByRole('alertdialog', { name: 'Delete your review?' })
    expect(dialog.textContent).toContain('Nobody has read it yet.')
    expect(api.calls.filter((call) => call.startsWith('DELETE'))).toEqual([])
    await press('Delete the review')

    expect(await screen.findByRole('button', { name: 'Write a review' })).toBeDefined()
    expect(screen.getByRole('status').textContent).toBe('Your review is deleted.')
    expect(api.calls).toContain(`DELETE /api/v1/reviews/mine/${product}`)
  })
})
