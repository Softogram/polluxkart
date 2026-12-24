import { inflateSync } from 'node:zlib'

/** One dot of a picture: red, green, blue and how solid it is, each from 0 to 255. */
export type Dot = [red: number, green: number, blue: number, solid: number]

export interface Picture {
  width: number
  height: number
  at(x: number, y: number): Dot
}

/**
 * Reads a PNG picture, the kind that the painter of next/og writes: 8 bits for each of red, green, blue and
 * how solid a dot is, in rows that are not interlaced. Anything else is refused, never read wrong.
 */
export function readPng(file: Uint8Array): Picture {
  const bytes = Buffer.from(file)
  if (!bytes.subarray(0, 8).equals(Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]))) {
    throw new Error('not a PNG picture')
  }

  const chunks = new Map<string, Buffer[]>()
  for (let at = 8; at < bytes.length;) {
    const length = bytes.readUInt32BE(at)
    const kind = bytes.toString('latin1', at + 4, at + 8)
    chunks.set(kind, [...(chunks.get(kind) ?? []), bytes.subarray(at + 8, at + 8 + length)])
    at += 12 + length
  }

  const header = chunks.get('IHDR')![0]!
  const [width, height] = [header.readUInt32BE(0), header.readUInt32BE(4)]
  const [depth, colours, interlaced] = [header[8], header[9], header[12]]
  if (depth !== 8 || colours !== 6 || interlaced !== 0) {
    throw new Error(`a PNG picture of a kind this cannot read: ${depth}, ${colours}, ${interlaced}`)
  }

  const rows = inflateSync(Buffer.concat(chunks.get('IDAT') ?? []))
  const stride = width * 4
  const dots = Buffer.alloc(stride * height)
  for (let y = 0; y < height; y++) {
    const filter = rows[y * (stride + 1)]!
    for (let x = 0; x < stride; x++) {
      const raw = rows[y * (stride + 1) + 1 + x]!
      const left = x >= 4 ? dots[y * stride + x - 4]! : 0
      const up = y > 0 ? dots[(y - 1) * stride + x]! : 0
      const upLeft = x >= 4 && y > 0 ? dots[(y - 1) * stride + x - 4]! : 0
      dots[y * stride + x] = (raw + guess(filter, left, up, upLeft)) & 0xff
    }
  }

  return {
    width,
    height,
    at: (x, y) => [...dots.subarray(y * stride + x * 4, y * stride + x * 4 + 4)] as Dot,
  }
}

/** What a row of a PNG picture adds to each byte, by the five filters that its first byte names. */
function guess(filter: number, left: number, up: number, upLeft: number): number {
  switch (filter) {
    case 0:
      return 0
    case 1:
      return left
    case 2:
      return up
    case 3:
      return Math.floor((left + up) / 2)
    case 4: {
      const estimate = left + up - upLeft
      const [a, b, c] = [left, up, upLeft].map((value) => Math.abs(estimate - value)) as [
        number,
        number,
        number,
      ]
      return a <= b && a <= c ? left : b <= c ? up : upLeft
    }
    default:
      throw new Error(`a PNG row with an unknown filter: ${filter}`)
  }
}
