// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { ProductPicture } from './ProductPicture'

afterEach(cleanup)

const FILES = [
  { address: 'https://media.example.com/a-320.jpg', width: 320, height: 160 },
  { address: 'https://media.example.com/a-640.jpg', width: 640, height: 320 },
]

it('offers every size, and keeps the place free', () => {
  render(<ProductPicture files={FILES} alt="Pocket 5" sizes="50vw" />)

  const picture = screen.getByRole('img', { name: 'Pocket 5' })
  expect(picture.getAttribute('src')).toBe('https://media.example.com/a-640.jpg')
  expect(picture.getAttribute('srcset')).toBe(
    'https://media.example.com/a-320.jpg 320w, https://media.example.com/a-640.jpg 640w',
  )
  expect(picture.getAttribute('width')).toBe('640')
  expect(picture.getAttribute('height')).toBe('320')
  expect(picture.getAttribute('loading')).toBe('lazy')
})

it('is chosen by its longer side, because it stands in a square', () => {
  const tall = [{ address: '/pictures/a-640.jpg', width: 213, height: 640 }]
  render(<ProductPicture files={tall} alt="Pocket 5" sizes="50vw" />)
  expect(screen.getByRole('img').getAttribute('srcset')).toBe('/pictures/a-640.jpg 640w')
})

it('does not wait with the picture that the page is about', () => {
  render(<ProductPicture files={FILES} alt="Pocket 5" sizes="50vw" first />)
  expect(screen.getByRole('img').getAttribute('loading')).toBe('eager')
  expect(screen.getByRole('img').getAttribute('fetchpriority')).toBe('high')
})
