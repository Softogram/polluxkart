// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it } from 'vitest'
import '@/test/dialog'
import { SidePanel } from './SidePanel'

beforeEach(() => {
  render(
    <SidePanel title="Categories" button="Categories">
      <p>What we sell</p>
      <a href="#audio">Audio</a>
    </SidePanel>,
  )
})
afterEach(cleanup)

const button = () => screen.getByRole('button', { name: 'Categories' })
const panel = () => screen.queryByRole('dialog', { name: 'Categories' })

it('opens, and closes with its button', async () => {
  expect(panel()).toBeNull()

  await userEvent.click(button())
  expect(panel()).not.toBeNull()

  await userEvent.click(screen.getByRole('button', { name: 'Close' }))
  expect(panel()).toBeNull()
})

it('is gone after a link in it was followed, because the header stays on the next page', async () => {
  await userEvent.click(button())
  await userEvent.click(screen.getByText('What we sell'))
  expect(panel()).not.toBeNull()

  await userEvent.click(screen.getByRole('link', { name: 'Audio' }))

  expect(panel()).toBeNull()
})

it('closes when somebody presses the dark area beside it', async () => {
  await userEvent.click(button())

  // For a browser, that area is the dialog itself.
  fireEvent.click(panel()!)

  expect(panel()).toBeNull()
})

it('tells the browser what its buttons do, for when our script is not there', () => {
  const { id } = document.querySelector('dialog')!
  const orders = [...document.querySelectorAll('button')].map((each) => [
    each.getAttribute('command'),
    each.getAttribute('commandfor'),
  ])

  expect(orders).toEqual([
    ['show-modal', id],
    ['close', id],
  ])
})
