// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import type { SpecField } from '@/lib/category'
import type { Product } from '@/lib/product'
import { standInApi } from '@/test/api'
import { SpecForm } from './SpecForm'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push }) }))

afterEach(cleanup)

const field = (id: string, kind: SpecField['kind'], label: string, more = {}) =>
  ({ id, kind, label, unit: null, choices: [], ...more }) as unknown as SpecField
const FIELDS = [
  field('size', 'NUMBER', 'Display size', { unit: 'inches' }),
  field('fiveG', 'YES_NO', '5G'),
  field('panel', 'CHOICE', 'Panel', { choices: ['LCD', 'OLED'] }),
  field('chip', 'TEXT', 'Chip'),
]
const nothing = { text: null, number: null, yesNo: null }

it('shows what is known, and sends what is known afterwards', async () => {
  const api = standInApi()
  api.answers('put', '/api/v1/admin/catalog/products/{id}/specifications', undefined)
  const specifications = [
    { ...nothing, field: 'size', number: 6.7 },
    { ...nothing, field: 'fiveG', yesNo: false },
    { ...nothing, field: 'chip', text: 'Exynos 1580' },
  ]
  const product = { id: 'p1', version: 7, specifications } as unknown as Product
  render(<SpecForm product={product} fields={FIELDS} />)

  expect(screen.getByLabelText<HTMLSelectElement>('5G').value).toBe('no')
  expect(screen.getByLabelText<HTMLSelectElement>('Panel').value).toBe('')
  await userEvent.selectOptions(screen.getByLabelText('Panel'), 'OLED')
  await userEvent.clear(screen.getByLabelText('Chip'))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/products/p1'))
  expect(api.calls).toContain('PUT /api/v1/admin/catalog/products/p1/specifications?version=7')
  expect(api.sent).toEqual([
    {
      items: [
        { ...nothing, field: 'size', number: 6.7 },
        { ...nothing, field: 'fiveG', yesNo: false },
        { ...nothing, field: 'panel', text: 'OLED' },
      ],
    },
  ])
})
