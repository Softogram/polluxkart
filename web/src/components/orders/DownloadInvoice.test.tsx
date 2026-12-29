// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderToString } from 'react-dom/server'
import { afterEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import { savedFiles } from '@/test/saved-files'
import { DownloadChallan, DownloadCreditNote, DownloadInvoice } from './DownloadInvoice'

const OF_ORDER = '/api/v1/orders/{number}/invoice'
const CREDIT_NOTE_OF_ORDER = '/api/v1/orders/{number}/credit-note'
const FOR_ADMIN = '/api/v1/admin/invoices/{prefix}/{year}/{running}/pdf'
const PDF = ['application/pdf', '%PDF-1.7 made up'] as const

const { saved } = savedFiles()

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

const button = () => screen.getByRole('button', { name: 'Download invoice PK/26-27/000123' })

// B1 of docs/design/test/issue-156-invoice-pdf-download.md
it("saves the PDF of the shopper's own order under the number of the invoice", async () => {
  const api = standInApi()
  api.handsOut('get', OF_ORDER, ...PDF)
  render(<DownloadInvoice invoice="PK/26-27/000123" order="PK2612-00042" />)

  await userEvent.click(button())

  expect((await screen.findByText('The invoice is downloading.')).getAttribute('role')).toBe(
    'status',
  )
  expect(api.calls).toEqual(['GET /api/v1/orders/PK2612-00042/invoice'])
  expect(saved.map(({ name }) => name)).toEqual(['invoice-PK-26-27-000123.pdf'])
  expect(saved[0]!.file.type).toBe('application/pdf')
  expect(await saved[0]!.file.text()).toBe('%PDF-1.7 made up')
  expect(document.querySelector('a[download]')).toBeNull()
})

// B2
it('asks by the number of the invoice for an admin', async () => {
  const api = standInApi()
  api.handsOut('get', FOR_ADMIN, ...PDF)
  render(<DownloadInvoice invoice="PK/26-27/000123" />)

  await userEvent.click(button())

  await screen.findByText('The invoice is downloading.')
  expect(api.calls).toEqual(['GET /api/v1/admin/invoices/PK/26-27/000123/pdf'])
  expect(saved.map(({ name }) => name)).toEqual(['invoice-PK-26-27-000123.pdf'])
})

// B3
it.each([
  [
    'invoice_unavailable',
    503,
    'The invoice cannot be fetched just now. Please try again in a moment.',
  ],
  ['invoice_not_found', 404, 'There is no invoice yet. An order gets it when it is shipped.'],
  ['order_not_found', 404, 'We could not find this order.'],
] as const)(
  'says %s in words, saves nothing, and may be pressed again',
  async (code, status, words) => {
    const api = standInApi()
    api.refuses('get', OF_ORDER, code, status)
    render(<DownloadInvoice invoice="PK/26-27/000123" order="PK2612-00042" />)

    await userEvent.click(button())

    expect((await screen.findByRole('alert')).textContent).toBe(words)
    expect(saved).toEqual([])
    expect(screen.getByRole('status').textContent).toBe('')
    expect(document.activeElement).toBe(button())

    api.handsOut('get', OF_ORDER, ...PDF)
    await userEvent.click(button())
    await screen.findByText('The invoice is downloading.')
    expect(screen.queryByRole('alert')).toBeNull()
    expect(saved).toHaveLength(1)
  },
)

// B4
it('takes one press at a time, and keeps the focus', async () => {
  const api = standInApi()
  api.handsOut('get', OF_ORDER, ...PDF)
  render(<DownloadInvoice invoice="PK/26-27/000123" order="PK2612-00042" />)

  button().focus()
  button().click()
  button().click()

  expect(await screen.findByText('The invoice is downloading.')).toBeDefined()
  expect(api.calls).toHaveLength(1)
  expect(saved).toHaveLength(1)
  expect(document.activeElement).toBe(button())
})

// B4
it('says that it cannot be pressed while the page has no script yet', () => {
  const html = renderToString(<DownloadInvoice invoice="PK/26-27/000123" order="PK2612-00042" />)

  expect(html).toContain('aria-disabled="true"')
})

// B1 of docs/design/test/issue-388-credit-note-pdf.md
it("saves the credit note of the shopper's own order under its own number", async () => {
  const api = standInApi()
  api.handsOut('get', CREDIT_NOTE_OF_ORDER, ...PDF)
  render(<DownloadCreditNote creditNote="CN/26-27/000012" order="PK2612-00042" />)

  await userEvent.click(
    screen.getByRole('button', { name: 'Download credit note CN/26-27/000012' }),
  )

  expect((await screen.findByText('The credit note is downloading.')).getAttribute('role')).toBe(
    'status',
  )
  expect(api.calls).toEqual(['GET /api/v1/orders/PK2612-00042/credit-note'])
  expect(saved.map(({ name }) => name)).toEqual(['credit-note-CN-26-27-000012.pdf'])
  expect(await saved[0]!.file.text()).toBe('%PDF-1.7 made up')
})

// B2 of docs/design/test/issue-388-credit-note-pdf.md
it('asks by the number of the credit note for an admin', async () => {
  const api = standInApi()
  api.handsOut('get', FOR_ADMIN, ...PDF)
  render(<DownloadCreditNote creditNote="CN/26-27/000012" />)

  await userEvent.click(
    screen.getByRole('button', { name: 'Download credit note CN/26-27/000012' }),
  )

  await screen.findByText('The credit note is downloading.')
  expect(api.calls).toEqual(['GET /api/v1/admin/invoices/CN/26-27/000012/pdf'])
  expect(saved.map(({ name }) => name)).toEqual(['credit-note-CN-26-27-000012.pdf'])
})

// B3 of docs/design/test/issue-388-credit-note-pdf.md
it.each([
  [
    'credit_note_unavailable',
    503,
    'The credit note cannot be fetched just now. Please try again in a moment.',
  ],
  [
    'credit_note_not_found',
    404,
    'There is no credit note. An order gets one when it comes back and its invoice is taken back.',
  ],
] as const)('says %s of a credit note in words, and saves nothing', async (code, status, words) => {
  const api = standInApi()
  api.refuses('get', CREDIT_NOTE_OF_ORDER, code, status)
  render(<DownloadCreditNote creditNote="CN/26-27/000012" order="PK2612-00042" />)

  await userEvent.click(
    screen.getByRole('button', { name: 'Download credit note CN/26-27/000012' }),
  )

  expect((await screen.findByRole('alert')).textContent).toBe(words)
  expect(saved).toEqual([])
})

// B2 of docs/design/test/issue-434-delivery-challan.md
it('asks by the number of the delivery challan for an admin, and saves it under that number', async () => {
  const api = standInApi()
  api.handsOut('get', FOR_ADMIN, ...PDF)
  render(<DownloadChallan challan="DC/26-27/000001" />)

  await userEvent.click(
    screen.getByRole('button', { name: 'Download delivery challan DC/26-27/000001' }),
  )

  expect(
    (await screen.findByText('The delivery challan is downloading.')).getAttribute('role'),
  ).toBe('status')
  expect(api.calls).toEqual(['GET /api/v1/admin/invoices/DC/26-27/000001/pdf'])
  expect(saved.map(({ name }) => name)).toEqual(['delivery-challan-DC-26-27-000001.pdf'])
  expect(await saved[0]!.file.text()).toBe('%PDF-1.7 made up')
})

// The failure table of docs/design/test/issue-434-delivery-challan.md
it.each([
  [
    'challan_unavailable',
    503,
    'The delivery challan cannot be fetched just now. Please try again in a moment.',
  ],
  ['challan_not_found', 404, 'There is no such delivery challan.'],
] as const)('says %s of a challan in words, and saves nothing', async (code, status, words) => {
  const api = standInApi()
  api.refuses('get', FOR_ADMIN, code, status)
  render(<DownloadChallan challan="DC/26-27/000001" />)

  await userEvent.click(
    screen.getByRole('button', { name: 'Download delivery challan DC/26-27/000001' }),
  )

  expect((await screen.findByRole('alert')).textContent).toBe(words)
  expect(saved).toEqual([])
})
