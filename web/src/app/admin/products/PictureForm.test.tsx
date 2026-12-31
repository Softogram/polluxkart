// @vitest-environment jsdom
import { Blob as BlobThatCanBeSent } from 'node:buffer'
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { SpecField } from '@/lib/category'
import { NoPicture } from '@/lib/jpeg'
import type { Product } from '@/lib/product'
import { standInApi } from '@/test/api'
import { PictureForm } from './PictureForm'

const push = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ push }) }))
// The test environment cannot paint. e2e/pictures.spec.ts uses the real one.
const asJpeg = vi.hoisted(() => vi.fn<(file: File) => Promise<Blob>>())
vi.mock('@/lib/jpeg', async (original) => ({ ...(await original<object>()), asJpeg }))

beforeEach(() => void asJpeg.mockResolvedValue(new BlobThatCanBeSent(['a JPEG']) as Blob))
afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

const COLOUR = { id: 'colour', label: 'Colour', choices: ['Black', 'Blue'] } as SpecField
const filesOf = (id: string) => [{ address: `/pictures/${id}-320.jpg`, width: 320, height: 320 }]
const item = (id: string, more = {}) => ({
  picture: id,
  files: filesOf(id),
  alt: `Picture ${id}`,
  field: null,
  value: null,
  ...more,
})
const productWith = (pictures: object[]) =>
  ({ id: 'p1', version: 7, name: 'Pocket 5', pictures }) as unknown as Product
const photo = (name: string) => new File(['made up'], name, { type: 'image/png' })
const PICTURES = '/api/v1/admin/catalog/products/{id}/pictures'

it('sends the pictures in their new order, with what each one shows', async () => {
  const api = standInApi()
  api.answers('put', PICTURES, undefined)
  const pictures = [item('a'), item('b', { field: 'colour', value: 'Blue' }), item('c')]
  render(<PictureForm product={productWith(pictures)} choices={[COLOUR]} />)

  await userEvent.click(screen.getByRole('button', { name: 'Earlier picture 2' }))
  await userEvent.click(screen.getByRole('button', { name: 'Remove picture 3' }))
  expect(screen.getByRole('status').textContent).toBe('Picture 3 is out of the list.')
  expect(document.activeElement).toBe(screen.getByRole('list'))
  const second = within(screen.getAllByRole('listitem')[1]!)
  await userEvent.clear(second.getByLabelText('What is to be seen on it'))
  await userEvent.type(second.getByLabelText('What is to be seen on it'), 'From the front')
  await userEvent.selectOptions(second.getByLabelText('Versions on it'), 'Colour: Black')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  await vi.waitFor(() => expect(push).toHaveBeenCalledExactlyOnceWith('/admin/products/p1'))
  expect(api.calls).toContain('PUT /api/v1/admin/catalog/products/p1/pictures?version=7')
  expect(api.sent).toEqual([
    {
      items: [
        { picture: 'b', alt: 'Picture b', field: 'colour', value: 'Blue' },
        { picture: 'a', alt: 'From the front', field: 'colour', value: 'Black' },
      ],
    },
  ])
})

it('moves a picture later, and only the first one is the main picture', async () => {
  const api = standInApi()
  api.answers('put', PICTURES, undefined)
  render(<PictureForm product={productWith([item('a'), item('b')])} choices={[]} />)
  expect(within(screen.getAllByRole('listitem')[0]!).getByText('Main picture')).toBeTruthy()
  expect(within(screen.getAllByRole('listitem')[1]!).queryByText('Main picture')).toBeNull()
  expect(screen.queryByRole('button', { name: 'Earlier picture 1' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Later picture 2' })).toBeNull()

  await userEvent.click(screen.getByRole('button', { name: 'Later picture 1' }))

  expect(screen.getByRole('status').textContent).toBe('Picture 1 is number 2 now.')
  expect(document.activeElement).toBe(screen.getByRole('list'))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))
  await vi.waitFor(() => expect(api.sent).toHaveLength(1))
  expect(api.sent).toEqual([
    {
      items: [expect.objectContaining({ picture: 'b' }), expect.objectContaining({ picture: 'a' })],
    },
  ])
})

it('asks for a text before it sends anything', async () => {
  const api = standInApi()
  render(<PictureForm product={productWith([item('a')])} choices={[]} />)

  await userEvent.clear(screen.getByLabelText('What is to be seen on it'))
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  expect(screen.getByText('Please fill this in.')).toBeDefined()
  expect(api.calls).toEqual([])
})

it('adds each picture that was chosen, and says which ones it cannot take', async () => {
  const api = standInApi()
  api.answers('post', '/api/v1/admin/media/pictures', { id: 'new', files: filesOf('new') })
  asJpeg.mockRejectedValueOnce(new NoPicture('This is no picture.'))
  render(<PictureForm product={productWith([])} choices={[]} />)

  await userEvent.upload(screen.getByLabelText('Add pictures'), [
    photo('page.png'),
    photo('front.png'),
    photo('front again.png'),
  ])

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain('page.png: This is no picture.')
  expect(alert.textContent).toContain('front again.png: It is in the list already.')
  expect(screen.getByRole('status').textContent).toMatch(/^Added\./)
  expect(api.sent).toEqual(['a JPEG', 'a JPEG'])
  expect(screen.getAllByRole('listitem')).toHaveLength(1)
  expect(screen.getByLabelText<HTMLInputElement>('What is to be seen on it').value).toBe('Pocket 5')
})

it('keeps the first ones when the store of pictures is down', async () => {
  const api = standInApi()
  api.refuses('post', '/api/v1/admin/media/pictures', 'picture_store_unavailable', 503)
  render(<PictureForm product={productWith([item('a')])} choices={[]} />)

  await userEvent.upload(screen.getByLabelText('Add pictures'), photo('front.png'))

  expect((await screen.findByRole('alert')).textContent).toContain('front.png: ')
  expect(screen.getByRole('status').textContent).toBe('')
  expect(screen.getAllByRole('listitem')).toHaveLength(1)
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Save' }).disabled).toBe(false)
})

it('takes no more than twelve', async () => {
  const eleven = Array.from({ length: 11 }, (_, at) => item(`p${at}`))
  const api = standInApi()
  api.answers('post', '/api/v1/admin/media/pictures', { id: 'new', files: filesOf('new') })
  render(<PictureForm product={productWith(eleven)} choices={[]} />)

  await userEvent.upload(screen.getByLabelText('Add pictures'), [photo('12.png'), photo('13.png')])

  expect((await screen.findByRole('alert')).textContent).toBe(
    '13.png: A product has up to 12 pictures.',
  )
  expect(screen.queryByLabelText('Add pictures')).toBeNull()
})
