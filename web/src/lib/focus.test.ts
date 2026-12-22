// @vitest-environment jsdom
import { afterEach, expect, it } from 'vitest'
import { focusOn } from './focus'

afterEach(() => document.body.replaceChildren())

function page() {
  document.body.innerHTML = '<h1>Your cart</h1><button>Next</button><p tabindex="-1">Kept</p>'
  const [heading, next, kept] = document.body.children as unknown as HTMLElement[]
  return { heading: heading!, next: next!, kept: kept! }
}

it('gives the focus to a heading, which takes it only until the focus goes on', () => {
  const { heading, next } = page()

  focusOn(heading)
  expect(document.activeElement).toBe(heading)

  next.focus()
  expect(heading.hasAttribute('tabindex')).toBe(false)
})

it('leaves alone what can take the focus anyway', () => {
  const { kept, next } = page()

  focusOn(kept)
  next.focus()

  expect(document.activeElement).toBe(next)
  expect(kept.getAttribute('tabindex')).toBe('-1')
})

it('does nothing when there is nothing', () => {
  expect(() => focusOn(null)).not.toThrow()
})
