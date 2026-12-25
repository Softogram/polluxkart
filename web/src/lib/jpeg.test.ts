// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { asJpeg, NoPicture, SIGNATURE_SIDES } from './jpeg'

// The test environment cannot paint, so these only write down what is asked of them.
const painted: unknown[][] = []
let size = { width: 0, height: 0 }

beforeEach(() => {
  painted.length = 0
  vi.stubGlobal('createImageBitmap', (file: File) =>
    file.name.startsWith('broken')
      ? Promise.reject(new DOMException('no picture'))
      : Promise.resolve({ ...size, close: () => undefined }),
  )
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
    fillRect: (...area: unknown[]) => painted.push(['white', ...area]),
    drawImage: (_: unknown, ...area: unknown[]) => painted.push(['picture', ...area]),
  } as unknown as null)
  vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation((done, type) =>
    done(new Blob(['made up'], { type })),
  )
})
afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

const file = (name: string, type: string) => new File(['made up'], name, { type })

it('makes a large picture smaller, on white', async () => {
  size = { width: 4000, height: 3000 }
  expect((await asJpeg(file('photo.png', 'image/png'))).type).toBe('image/jpeg')
  expect(painted).toEqual([
    ['white', 0, 0, 1600, 1200],
    ['picture', 0, 0, 1600, 1200],
  ])
})

it('leaves a smaller one as large as it is', async () => {
  size = { width: 640, height: 10 }
  await asJpeg(file('photo.webp', 'image/webp'))
  expect(painted.at(-1)).toEqual(['picture', 0, 0, 640, 10])
})

it.each([
  ['broken.png', 'image/png', /no picture that we can read/],
  ['drawing.svg', 'image/svg+xml', /no picture that we can read/],
  ['small.jpg', 'image/jpeg', /too small/],
])('refuses %s', async (name, type, reason) => {
  size = { width: 639, height: 639 }
  const refused = asJpeg(file(name, type))
  await expect(refused).rejects.toThrow(NoPicture)
  await expect(refused).rejects.toThrow(reason)
})

it('makes a signature as small as an invoice needs it, and says what is too small for one', async () => {
  size = { width: 1200, height: 400 }
  await asJpeg(file('signature.png', 'image/png'), SIGNATURE_SIDES)
  expect(painted.at(-1)).toEqual(['picture', 0, 0, 600, 200])

  size = { width: 200, height: 60 }
  await asJpeg(file('signature.png', 'image/png'), SIGNATURE_SIDES)
  expect(painted.at(-1)).toEqual(['picture', 0, 0, 200, 60])

  size = { width: 199, height: 60 }
  await expect(asJpeg(file('signature.png', 'image/png'), SIGNATURE_SIDES)).rejects.toThrow(
    'One side needs at least 200 pixels.',
  )
})
