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
      dots[y * stride + x] = (raw + added(filter, left)) & 0xff
    }
  }

  return {
    width,
    height,
    at: (x, y) => [...dots.subarray(y * stride + x * 4, y * stride + x * 4 + 4)] as Dot,
  }
}

/**
 * What a row of a PNG picture adds to each of its bytes, by the filter that the row's first byte names. The
 * painter of next/og writes every row with filter 1, which adds the byte to the left. The other three filters
 * are refused rather than read without a test.
 */
function added(filter: number, left: number): number {
  if (filter === 0) return 0
  if (filter === 1) return left
  throw new Error(`a PNG row with a filter that this does not read: ${filter}`)
}
