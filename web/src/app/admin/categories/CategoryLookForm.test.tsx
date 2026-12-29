// @vitest-environment jsdom
import { Blob as BlobThatCanBeSent } from 'node:buffer'
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Category } from '@/lib/category'
import { NoPicture } from '@/lib/jpeg'
import { standInApi } from '@/test/api'
import { CategoryLookForm, type Look } from './CategoryLookForm'

// The rows W1 to W6 of docs/design/test/issue-436-category-picture.md.

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))
// The test environment cannot paint. e2e/category-look.spec.ts uses the real one.
const asJpeg = vi.hoisted(() => vi.fn<(file: File) => Promise<Blob>>())
vi.mock('@/lib/jpeg', async (original) => ({ ...(await original<object>()), asJpeg }))

beforeEach(() => void asJpeg.mockResolvedValue(new BlobThatCanBeSent(['a JPEG']) as Blob))
afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

const TVS: Category = {
  id: 'c1',
  version: 4,
  slug: 'tvs',
  name: 'TVs',
  parent: null,
  hsnCode: null,
  gstRateBps: null,
}
const filesOf = (id: string) => [{ address: `/pictures/${id}-320.jpg`, width: 320, height: 240 }]
const LOOK = '/api/v1/admin/catalog/categories/{id}/look'
const PICTURES = '/api/v1/admin/media/pictures'
const photo = (name: string) => new File(['made up'], name, { type: 'image/png' })
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

function formWith(look: Look) {
  render(<CategoryLookForm category={TVS} look={look} />)
  return within(screen.getByRole('group', { name: 'Icon' }))
}

it('offers the 24 icons and the parcel, and begins with the one chosen', () => {
  standInApi()
  const icons = formWith({ icon: 'TELEVISION', picture: null })

  const choices = icons.getAllByRole('radio')
  expect(choices).toHaveLength(25)
  expect(icons.getByRole('radio', { name: 'None, a parcel' })).toBe(choices[0])
  expect(icons.getByRole<HTMLInputElement>('radio', { name: 'Televisions' }).checked).toBe(true)
  expect(screen.queryByRole('button', { name: 'Remove the picture' })).toBeNull()
  expect(screen.getByLabelText('Upload a picture')).toBeDefined()
})

it('saves another icon with the version that the page shows, and reads the page again', async () => {
  const api = standInApi()
  api.answers('put', LOOK, undefined)
  const icons = formWith({ icon: 'TELEVISION', picture: null })

  await userEvent.click(icons.getByRole('radio', { name: 'Speakers' }))
  await press('Save')

  await vi.waitFor(() => expect(screen.getByRole('status').textContent).toBe('Saved.'))
  expect(api.calls).toContain('PUT /api/v1/admin/catalog/categories/c1/look?version=4')
  expect(api.sent).toEqual([{ icon: 'SPEAKER', picture: null }])
  expect(refresh).toHaveBeenCalledOnce()
})

it('sends no icon for the parcel', async () => {
  const api = standInApi()
  api.answers('put', LOOK, undefined)
  const icons = formWith({ icon: 'TELEVISION', picture: null })

  await userEvent.click(icons.getByRole('radio', { name: 'None, a parcel' }))
  await press('Save')

  await vi.waitFor(() => expect(api.sent).toEqual([{ icon: null, picture: null }]))
})

it('uploads a chosen picture, shows it, and sends it with the icon', async () => {
  const api = standInApi()
  api.answers('post', PICTURES, { id: 'new', files: filesOf('new') })
  api.answers('put', LOOK, undefined)
  formWith({ icon: 'TELEVISION', picture: null })

  await userEvent.upload(screen.getByLabelText('Upload a picture'), photo('front.png'))

  await vi.waitFor(() =>
    expect(screen.getByRole('status').textContent).toBe('Uploaded. Press "Save" to show it.'),
  )
  expect(screen.getByRole<HTMLImageElement>('img', { name: 'The picture of TVs' }).src).toContain(
    '/pictures/new-320.jpg',
  )
  expect(screen.getByLabelText('Change the picture')).toBeDefined()
  await press('Save')
  await vi.waitFor(() =>
    expect(api.sent).toEqual(['a JPEG', { icon: 'TELEVISION', picture: 'new' }]),
  )
})

it('takes the picture away and keeps the icon for when it is gone', async () => {
  const api = standInApi()
  api.answers('put', LOOK, undefined)
  formWith({ icon: 'TELEVISION', picture: { id: 'old', files: filesOf('old') } })

  await press('Remove the picture')

  expect(screen.queryByRole('img')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe(
    'The picture is out. Press "Save" to keep it so.',
  )
  await press('Save')
  await vi.waitFor(() => expect(api.sent).toEqual([{ icon: 'TELEVISION', picture: null }]))
})

it('keeps what was chosen when another admin saved first', async () => {
  const api = standInApi()
  api.refuses('put', LOOK, 'concurrent_update', 409)
  const icons = formWith({ icon: null, picture: null })

  await userEvent.click(icons.getByRole('radio', { name: 'Fans' }))
  await press('Save')

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain('load the page again')
  expect(screen.queryByText('Saved.')).toBeNull()
  expect(icons.getByRole<HTMLInputElement>('radio', { name: 'Fans' }).checked).toBe(true)
  expect(refresh).not.toHaveBeenCalled()
})

it('names a file that is no picture, and sends nothing', async () => {
  const api = standInApi()
  asJpeg.mockRejectedValueOnce(new NoPicture('This is no picture.'))
  formWith({ icon: null, picture: null })

  await userEvent.upload(screen.getByLabelText('Upload a picture'), photo('page.png'))

  expect((await screen.findByRole('alert')).textContent).toBe('page.png: This is no picture.')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(api.calls.filter((call) => !call.endsWith('/csrf'))).toEqual([])
})

it('says beside the field that a picture is gone from the shop', async () => {
  const api = standInApi()
  api.refuses('put', LOOK, 'category_picture_unknown', 400)
  formWith({ icon: null, picture: { id: 'gone', files: filesOf('gone') } })

  await press('Save')

  const field = screen.getByLabelText('Change the picture')
  await vi.waitFor(() => expect(field.getAttribute('aria-invalid')).toBe('true'))
  expect(
    document.getElementById(field.getAttribute('aria-describedby')!.split(' ')[1]!)?.textContent,
  ).toBe('This picture is not in the shop any more. Please upload it again.')
})
