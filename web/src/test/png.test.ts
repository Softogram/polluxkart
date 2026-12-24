import { deflateSync } from 'node:zlib'
import { describe, expect, it } from 'vitest'
import { readPng } from './png'

describe('readPng', () => {
  it('reads each dot of a row written as it is and of a row that adds the byte to its left', () => {
    const picture = readPng(png(2, 2, [rowAsItIs(DOTS[0]!), rowFromTheLeft(DOTS[1]!)]))

    expect([picture.width, picture.height]).toEqual([2, 2])
    expect([picture.at(0, 0), picture.at(1, 0), picture.at(0, 1), picture.at(1, 1)]).toEqual(
      DOTS.flat(),
    )
  })

  it('refuses a row with a filter that it does not read', () => {
    const picture = png(2, 1, [[2, ...DOTS[0]!.flat()]])

    expect(() => readPng(picture)).toThrow('a PNG row with a filter that this does not read: 2')
  })

  it('refuses a picture of another kind, and a file that is no picture', () => {
    expect(() => readPng(png(2, 1, [rowAsItIs(DOTS[0]!)], 2))).toThrow('a kind this cannot read')
    expect(() => readPng(new TextEncoder().encode('<svg></svg>'))).toThrow('not a PNG picture')
  })
})

/** Two rows of two dots each, red, green, blue and how solid. */
const DOTS = [
  [
    [31, 41, 46, 255],
    [32, 197, 181, 255],
  ],
  [
    [128, 204, 51, 255],
    [0, 0, 0, 0],
  ],
]

const rowAsItIs = (dots: number[][]) => [0, ...dots.flat()]

const rowFromTheLeft = (dots: number[][]) => {
  const bytes = dots.flat()
  return [1, ...bytes.map((byte, i) => (byte - (i >= 4 ? bytes[i - 4]! : 0) + 256) & 0xff)]
}

/** A PNG file as the standard lays it out. Its checksums are zeros, which readPng does not read. */
function png(width: number, height: number, rows: number[][], colours = 6) {
  const chunk = (kind: string, data: Buffer) => {
    const length = Buffer.alloc(4)
    length.writeUInt32BE(data.length)
    return Buffer.concat([length, Buffer.from(kind, 'latin1'), data, Buffer.alloc(4)])
  }
  const header = Buffer.alloc(13)
  header.writeUInt32BE(width, 0)
  header.writeUInt32BE(height, 4)
  header.set([8, colours, 0, 0, 0], 8)
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    chunk('IHDR', header),
    chunk('IDAT', deflateSync(Buffer.from(rows.flat()))),
    chunk('IEND', Buffer.alloc(0)),
  ])
}
