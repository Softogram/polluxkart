// @vitest-environment jsdom
import { Blob as BlobThatCanBeSent } from 'node:buffer'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { NoPicture, SIGNATURE_SIDES } from '@/lib/jpeg'
import { standInApi } from '@/test/api'
import { COMPLETE, NOTHING_YET } from '@/test/tax-settings'
import { SignatureForm } from './SignatureForm'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))
// The test environment cannot paint. e2e/tax-settings.spec.ts uses the real one.
const asJpeg = vi.hoisted(() => vi.fn<(file: File, sides: object) => Promise<Blob>>())
vi.mock('@/lib/jpeg', async (original) => ({ ...(await original<object>()), asJpeg }))

beforeEach(() => void asJpeg.mockResolvedValue(new BlobThatCanBeSent(['a JPEG']) as Blob))
afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

const SIGNATURE = '/api/v1/admin/invoices/settings/signature'
const photo = new File(['made up'], 'signature.png', { type: 'image/png' })

const chosen = () => screen.getByLabelText<HTMLInputElement>('Picture of the signature')
const save = () => userEvent.click(screen.getByRole('button', { name: 'Save the signature' }))
const puts = (calls: readonly string[]) => calls.filter((call) => call.startsWith('PUT'))

it('says that there is none yet', () => {
  render(<SignatureForm signature={NOTHING_YET.signature} />)

  expect(screen.getByText('There is no signature yet.')).toBeTruthy()
  expect(screen.queryByRole('img')).toBeNull()
})

it('shows the one that is there, from the address that only admins may open', () => {
  render(<SignatureForm signature={COMPLETE.signature} />)

  const picture = screen.getByRole('img', { name: 'The signature that invoices carry' })
  expect(picture.getAttribute('src')).toBe(`${SIGNATURE}?picture=${COMPLETE.signature.sha256}`)
  expect(screen.queryByText('There is no signature yet.')).toBeNull()
})

it('makes a small JPEG of the picture, and saves it with the version that it showed', async () => {
  const api = standInApi()
  api.answers('put', SIGNATURE, undefined)
  render(<SignatureForm signature={COMPLETE.signature} />)

  await userEvent.upload(chosen(), photo)
  await save()

  expect((await screen.findByText('Saved.')).getAttribute('role')).toBe('status')
  expect(asJpeg).toHaveBeenCalledExactlyOnceWith(photo, SIGNATURE_SIDES)
  expect(puts(api.calls)).toEqual([`PUT ${SIGNATURE}?version=2`])
  expect(api.sent).toEqual(['a JPEG'])
  expect(refresh).toHaveBeenCalledOnce()
})

it('asks for a picture before it sends anything', async () => {
  const api = standInApi()
  render(<SignatureForm signature={NOTHING_YET.signature} />)

  await save()

  expect(screen.getByText('Please choose a picture first.')).toBeTruthy()
  expect(chosen().getAttribute('aria-invalid')).toBe('true')
  expect(document.activeElement).toBe(chosen())
  expect(api.calls).toEqual([])
})

it('says why it cannot take a file, and sends nothing', async () => {
  const api = standInApi()
  asJpeg.mockRejectedValue(new NoPicture('It is too small.'))
  render(<SignatureForm signature={NOTHING_YET.signature} />)

  await userEvent.upload(chosen(), photo)
  await save()

  expect(await screen.findByText('It is too small.')).toBeTruthy()
  expect(puts(api.calls)).toEqual([])
  expect(refresh).not.toHaveBeenCalled()
})

it.each([
  ['signature_unreadable', 400, /no picture that we can read/],
  ['signature_wrong_size', 400, /too small or too large/],
  ['payload_too_large', 413, /choose a smaller file/],
  ['concurrent_update', 409, /Somebody changed this at the same time/],
] as const)('says at the field what %s means', async (code, status, words) => {
  const api = standInApi()
  api.refuses('put', SIGNATURE, code, status)
  render(<SignatureForm signature={COMPLETE.signature} />)

  await userEvent.upload(chosen(), photo)
  await save()

  expect(await screen.findByText(words)).toBeTruthy()
  expect(chosen().getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).not.toHaveBeenCalled()
  // The mistake goes away with the next picture.
  api.answers('put', SIGNATURE, undefined)
  await save()
  await screen.findByText('Saved.')
  expect(screen.queryByText(words)).toBeNull()
})
