// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import type { Product } from '@/lib/product'
import { standInApi } from '@/test/api'
import { SaleButton } from './ProductActions'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

afterEach(cleanup)

const DRAFT = { id: 'p1', version: 7, status: 'DRAFT', missing: [] } as unknown as Product

it('puts a product on sale, and takes it off', async () => {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/catalog/products/{id}/publish', undefined)
  api.answers('post', '/api/v1/admin/catalog/products/{id}/archive', undefined)

  const { rerender } = render(<SaleButton product={DRAFT} />)
  await userEvent.click(screen.getByRole('button', { name: 'Put it on sale' }))
  await screen.findByText('Shoppers can see it now.')
  expect(api.calls).toContain('POST /api/v1/admin/catalog/products/p1/publish?version=7')

  // The server's new page comes once the press is done. Its words can show a moment before its transition
  // ends, and a page that came in between waited for the transition and showed the old button (seen once).
  const button = screen.getByRole('button', { name: 'Put it on sale' })
  await waitFor(() => expect(button.getAttribute('aria-busy')).toBeNull())
  rerender(<SaleButton product={{ ...DRAFT, version: 8, status: 'PUBLISHED' }} />)
  await userEvent.click(screen.getByRole('button', { name: 'Take it off sale' }))
  await screen.findByText('Shoppers do not find it any more.')
  expect(api.calls).toContain('POST /api/v1/admin/catalog/products/p1/archive?version=8')
})

it('waits until nothing is missing', () => {
  render(<SaleButton product={{ ...DRAFT, missing: ['VERSION'] }} />)
  const button = screen.getByRole<HTMLButtonElement>('button', { name: 'Put it on sale' })
  expect(button.disabled).toBe(true)
})
