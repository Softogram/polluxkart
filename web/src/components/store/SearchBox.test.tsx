// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { SearchBox } from './SearchBox'

let address = new URL('https://shop')
vi.mock('next/navigation', async (original) => ({
  ...(await original<object>()),
  useRouter: () => ({}),
  usePathname: () => address.pathname,
  useSearchParams: () => address.searchParams,
}))

afterEach(cleanup)

const boxAt = (page: string) => {
  address = new URL(page, 'https://shop')
  render(<SearchBox />)
  return screen.getByRole<HTMLInputElement>('searchbox', { name: /^Search for a product/ })
}

it('holds what was searched, for the next search, which begins without filters', () => {
  const box = boxAt('/search?q=+galaxy&brand=samsung')

  expect(box.value).toBe('galaxy')
  const form = screen.getByRole<HTMLFormElement>('search')
  expect(form.getAttribute('action')).toBe('/search')
  expect([...new FormData(form).keys()]).toEqual(['q'])
  expect(screen.getByRole('button', { name: 'Search' })).toHaveProperty('type', 'submit')
})

it('takes no more than the API reads', () => {
  expect(boxAt(`/search?q=${'a'.repeat(101)}`).value).toBe('a'.repeat(100))
  expect(screen.getByRole<HTMLInputElement>('searchbox').maxLength).toBe(100)
})

it('is empty on every other page', () => {
  expect(boxAt('/about?q=galaxy').value).toBe('')
})
