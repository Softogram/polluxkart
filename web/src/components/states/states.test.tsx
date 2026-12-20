// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ShoppingBag } from 'lucide-react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ChosenFilter } from './ChosenFilters'
import { Failed } from './Failed'
import { Empty, Loading, NoMatches, Skeleton } from './States'

const refresh = vi.fn()
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => refresh.mockClear())
afterEach(cleanup)

describe('Loading', () => {
  it('tells a screen reader that something is coming, and nothing about the grey boxes', () => {
    render(
      <Loading what="Loading products">
        <Skeleton size="h-40 w-full" />
      </Loading>,
    )

    const state = screen.getByRole('status')
    expect(state.getAttribute('aria-busy')).toBe('true')
    expect(state.textContent).toBe('Loading products')
  })
})

describe('Empty', () => {
  it('says what is not there yet, and leads on', () => {
    render(
      <Empty
        icon={ShoppingBag}
        title="Your cart is empty"
        next={{ href: '/', text: 'Continue shopping' }}
      >
        You have not added anything yet.
      </Empty>,
    )

    expect(screen.getByRole('heading', { name: 'Your cart is empty' })).toBeTruthy()
    const next = screen.getByRole('link', { name: 'Continue shopping' })
    expect(next.getAttribute('href')).toBe('/')
  })
})

describe('NoMatches', () => {
  it('names the filters, and takes them away', () => {
    const filters: ChosenFilter[] = [
      { text: 'Samsung', without: '/search?maxPrice=20000' },
      { text: 'Up to ₹20,000', without: '/search?brand=samsung' },
    ]
    render(<NoMatches filters={filters} withoutFilters="/" />)

    expect(screen.getByRole('heading', { name: 'Nothing matches your filters' })).toBeTruthy()
    const chosen = within(screen.getByRole('list', { name: 'Chosen filters' }))
    expect(
      chosen
        .getAllByRole('link')
        .map((link) => [link.getAttribute('aria-label'), link.getAttribute('href')]),
    ).toEqual([
      ['Take away Samsung', '/search?maxPrice=20000'],
      ['Take away Up to ₹20,000', '/search?brand=samsung'],
    ])
    expect(screen.getByRole('link', { name: 'Clear filters' }).getAttribute('href')).toBe('/')
  })
})

describe('the heading', () => {
  const failed = (isPage?: boolean) =>
    render(
      <Failed reference={null} isPage={isPage}>
        We could not load your orders.
      </Failed>,
    )

  it('is the one of the page when there is nothing else on it', () => {
    failed(true)
    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('That did not work')
  })

  it('stands below the one of the page otherwise', () => {
    failed()
    expect(screen.getByRole('heading', { level: 2 }).textContent).toBe('That did not work')
  })
})

describe('Failed', () => {
  it('says what happened, with a reference for support', () => {
    render(<Failed reference="request-1">We could not load your orders.</Failed>)

    expect(screen.getByRole('alert').textContent).toContain('We could not load your orders.')
    expect(screen.getByText('request-1')).toBeTruthy()
  })

  it('leaves the reference out when there is none', () => {
    render(<Failed reference={null}>We could not reach PolluxKart.</Failed>)

    expect(screen.queryByText(/Reference/)).toBeNull()
  })

  it('asks the server for the page again, once per press', async () => {
    render(<Failed reference={null}>We could not load your orders.</Failed>)
    expect(refresh).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(refresh).toHaveBeenCalledOnce()
  })

  it('does what the page says instead, and takes no second press meanwhile', async () => {
    let finish = () => {}
    const onRetry = vi.fn(() => new Promise<void>((done) => (finish = done)))
    render(
      <Failed reference={null} onRetry={onRetry}>
        We could not load your orders.
      </Failed>,
    )
    const button = screen.getByRole<HTMLButtonElement>('button', { name: 'Try again' })

    await userEvent.click(button)
    await userEvent.click(button)

    expect(onRetry).toHaveBeenCalledOnce()
    expect(refresh).not.toHaveBeenCalled()
    finish()
    await vi.waitFor(() => expect(button.disabled).toBe(false))
  })
})
