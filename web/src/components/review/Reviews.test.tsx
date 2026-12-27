// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it } from 'vitest'
import { standInApi } from '@/test/api'
import { GALAXY } from '@/test/product'
import { ASHA, moreReviews, NONE, THREE, VIKRAM } from '@/test/reviews'
import { Reviews } from './Reviews'

afterEach(cleanup)

const REVIEWS = '/api/v1/reviews'
const product = GALAXY.id

const reviews = () => screen.queryAllByRole('article')
const filledStars = (place: Element) => place.querySelectorAll('svg.fill-warning').length

describe('the reviews of a product', () => {
  // W1: nothing is made up.
  it('says that there are none yet, with no star and no number', () => {
    const { container } = render(<Reviews product={product} page={NONE} />)

    expect(container.textContent).toBe('No reviews yet.')
    expect(container.querySelector('svg')).toBeNull()
    expect(container.textContent).not.toMatch(/[0-9]/)
  })

  // W2
  it('shows the average in words and as stars, the count, each star, and each review', () => {
    render(<Reviews product={product} page={THREE} />)

    const average = screen.getByText('4.3 out of 5, from 3 reviews')
    expect(filledStars(average.parentElement!)).toBe(4)
    expect(
      within(screen.getByRole('list', { name: 'Reviews by their stars' }))
        .getAllByRole('listitem')
        .map((star) => star.textContent),
    ).toEqual(['5 stars: 1', '4 stars: 2', '3 stars: 0', '2 stars: 0', '1 star: 0'])
    expect(reviews()).toHaveLength(2)
    const [asha, vikram] = reviews() as [HTMLElement, HTMLElement]
    expect(filledStars(asha)).toBe(5)
    expect(within(asha).getByText('5 stars out of 5')).toBeDefined()
    expect(within(asha).getByRole('heading', { level: 3 }).textContent).toBe('Lasts two days')
    expect(within(asha).getByText(/The battery/).textContent).toBe(ASHA.text)
    expect(within(asha).getByText(/The battery/).className).toContain('whitespace-pre-line')
    for (const words of [
      'Asha',
      'Verified purchase',
      'Bought: Black, 128 GB',
      '20 December 2026',
    ]) {
      expect(within(asha).getByText(words)).toBeDefined()
    }
    expect(within(vikram).getByText('4 stars out of 5')).toBeDefined()
    expect(within(vikram).queryByText(/Bought/)).toBeNull()
    // Published at 18:40 in London, which is already the next day in India.
    expect(within(vikram).getByText('19 December 2026')).toBeDefined()
    expect(screen.queryByRole('button', { name: 'Show more reviews' })).toBeNull()
  })

  // W3
  it('shows what a shopper typed as letters, and makes no element of it', () => {
    const typed = {
      ...ASHA,
      title: '<script>alert("title")</script>',
      text: '<b>bold</b> <img src=x onerror=alert(1)>',
      shownAs: '<i>Asha</i>',
    }

    const { container } = render(<Reviews product={product} page={{ ...THREE, items: [typed] }} />)

    expect(container.querySelector('script, b, img, i')).toBeNull()
    expect(screen.getByRole('heading', { level: 3 }).textContent).toBe(typed.title)
    expect(screen.getByText(/bold/).textContent).toBe(typed.text)
    expect(screen.getByText('<i>Asha</i>')).toBeDefined()
  })

  // W4
  it('says that it could not load them, and shows no rating', () => {
    const { container } = render(<Reviews product={product} page={undefined} />)

    expect(container.textContent).toBe(
      'We could not load the reviews just now. Open the page again in a moment to see them.',
    )
    expect(container.querySelector('svg')).toBeNull()
  })
})

describe('more reviews', () => {
  const tenMore = moreReviews(10, 100)
  const lastThree = moreReviews(3, 200)

  // W5
  it('come ten at a time below the others, and the button goes with the last', async () => {
    const api = standInApi()
    api.answers('get', REVIEWS, (asked) =>
      asked.get('cursor') === 'first'
        ? { summary: THREE.summary, items: tenMore, nextCursor: 'second' }
        : { summary: THREE.summary, items: lastThree, nextCursor: null },
    )
    render(<Reviews product={product} page={{ ...THREE, nextCursor: 'first' }} />)

    await userEvent.click(screen.getByRole('button', { name: 'Show more reviews' }))

    await screen.findByText('Review 100')
    expect(reviews()).toHaveLength(12)
    expect(document.activeElement!.textContent).toContain('Review 100')

    await userEvent.click(screen.getByRole('button', { name: 'Show more reviews' }))

    await screen.findByText('Review 202')
    expect(reviews()).toHaveLength(15)
    expect(document.activeElement!.textContent).toContain('Review 200')
    expect(screen.queryByRole('button', { name: 'Show more reviews' })).toBeNull()
    expect(api.calls).toEqual([
      `GET ${REVIEWS}?product=${product}&cursor=first`,
      `GET ${REVIEWS}?product=${product}&cursor=second`,
    ])
    expect(new Set(reviews().map((review) => review.textContent)).size).toBe(15)
  })

  it('say what went wrong, and the button stays for another try', async () => {
    standInApi().refuses('get', REVIEWS, 'internal_error', 500)
    render(<Reviews product={product} page={{ ...THREE, nextCursor: 'first' }} />)
    const button = screen.getByRole('button', { name: 'Show more reviews' })

    await userEvent.click(button)

    expect(await screen.findByRole('alert')).toBeDefined()
    expect(reviews()).toHaveLength(2)
    expect(document.activeElement).toBe(button)
    expect(reviews()[1]!.textContent).toContain(VIKRAM.title)
  })
})
