// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import decodeQR from 'qr/decode.js'
import { afterEach, expect, it } from 'vitest'
import { QrCode } from './QrCode'

afterEach(cleanup)

it('can be read by a camera', () => {
  const text = `otpauth://totp/polluxkart.com:priya%40example.com?secret=${'MADE'.repeat(8)}`
  render(<QrCode text={text} label="Scan me" />)
  const picture = screen.getByRole('img', { name: 'Scan me' })
  const size = Number(picture.getAttribute('viewBox')!.split(' ')[2])

  // Paints the squares as a photo, each 8 pixels wide.
  const width = size * 8
  const photo = new Uint8ClampedArray(width * width * 4).fill(255)
  for (const [, x, y] of picture.innerHTML.matchAll(/M(\d+) (\d+)h1v1h-1z/g))
    for (let row = 0; row < 8; row++)
      for (let column = 0; column < 8; column++) {
        const pixel = ((Number(y) * 8 + row) * width + Number(x) * 8 + column) * 4
        photo.set([0, 0, 0], pixel)
      }

  expect(decodeQR({ width, height: width, data: photo })).toBe(text)
})
