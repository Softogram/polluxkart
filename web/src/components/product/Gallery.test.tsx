// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it } from 'vitest'
import '@/test/dialog'
import { GALAXY } from '@/test/product'
import { Gallery } from './Gallery'

afterEach(cleanup)

const [BOX, GREEN, BLACK] = GALAXY.pictures as [
  (typeof GALAXY.pictures)[0],
  (typeof GALAXY.pictures)[0],
  (typeof GALAXY.pictures)[0],
]

const dialog = () => screen.getByRole('dialog', { name: 'Pictures of Galaxy A56' })
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const large = () => [
  within(dialog()).getByRole('status').textContent,
  dialog().querySelector('img')!.getAttribute('src'),
]

it('shows the first picture large, and waits with the others', () => {
  render(<Gallery name="Galaxy A56" pictures={[BLACK, BOX]} />)

  const [first, second] = screen.getAllByRole('img')
  expect(first!.getAttribute('alt')).toBe('In black')
  expect(first!.getAttribute('loading')).toBe('eager')
  expect(second!.getAttribute('alt')).toBe('The box')
  expect(second!.getAttribute('loading')).toBe('lazy')
})

it('opens what was pressed as large as the screen, and goes round from there', async () => {
  render(<Gallery name="Galaxy A56" pictures={[BLACK, BOX, GREEN]} />)
  expect(screen.queryByRole('dialog')).toBeNull()

  await userEvent.click(screen.getByRole('link', { name: 'Show larger: The box' }))
  expect(large()).toEqual(['The box', BOX.files[1]!.address])
  expect(within(dialog()).getByText('2 of 3')).toBeDefined()

  await press('The next picture')
  expect(large()).toEqual(['In green', GREEN.files[1]!.address])
  await press('The next picture')
  expect(large()).toEqual(['In black', BLACK.files[1]!.address])
  await press('The picture before')
  expect(large()).toEqual(['In green', GREEN.files[1]!.address])

  await press('Close')
  expect(screen.queryByRole('dialog')).toBeNull()
})

it('needs no buttons for a single picture', async () => {
  render(<Gallery name="Galaxy A56" pictures={[BOX]} />)

  await userEvent.click(screen.getByRole('link'))

  expect(screen.getAllByRole('button').map((button) => button.ariaLabel)).toEqual(['Close'])
  expect(screen.queryByText('1 of 1')).toBeNull()
})

// Somebody looks at the third picture of the black one, and then chooses the green one, which has two.
it('can get fewer pictures', async () => {
  const { rerender } = render(<Gallery name="Galaxy A56" pictures={[BLACK, BOX, GREEN]} />)
  await userEvent.click(screen.getByRole('link', { name: 'Show larger: In green' }))
  await press('Close')

  rerender(<Gallery name="Galaxy A56" pictures={[GREEN, BOX]} />)
  expect(screen.getAllByRole('link')).toHaveLength(2)
})

it('leads to the file itself where our script does not run', () => {
  render(<Gallery name="Galaxy A56" pictures={[BOX]} />)

  expect(screen.getByRole('link').getAttribute('href')).toBe(BOX.files[1]!.address)
})
