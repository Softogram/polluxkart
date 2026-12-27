// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { standInApi } from '@/test/api'
import AccountDeletedPage from './page'

afterEach(cleanup)

// W14
it('says that it is done and what stays, and asks the API nothing', () => {
  const api = standInApi()

  render(<AccountDeletedPage />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Your account is deleted')
  expect(screen.getByText(/one last email/)).toBeDefined()
  expect(screen.getByText(/8 years/)).toBeDefined()
  expect(
    screen.getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')]),
  ).toEqual([
    ['A new account', '/register'],
    ['Go on to the shop', '/'],
  ])
  expect(api.calls).toEqual([])
})
