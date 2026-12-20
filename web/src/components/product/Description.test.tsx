import { renderToStaticMarkup } from 'react-dom/server'
import { expect, it } from 'vitest'
import { Description } from './Description'

/** Without the names of the styles. */
const draw = (text: string) =>
  renderToStaticMarkup(<Description text={text} />)
    .replace(/ class="[^"]*"/g, '')
    .replace(/^<div>|<\/div>$/g, '')

it('keeps the paragraphs and the lines that an admin typed', () => {
  expect(draw('A bright display.\nA big battery.\n\nMade for India.')).toBe(
    '<p>A bright display.<br/>A big battery.</p><p>Made for India.</p>',
  )
})

it('makes a list, a heading and bold words', () => {
  expect(draw('# In the box\n- The phone\n- A **fast** charger\nNo earphones.')).toBe(
    '<h3>In the box</h3><ul><li>The phone</li><li>A <strong>fast</strong> charger</li></ul><p>No earphones.</p>',
  )
})

it('shows a sign that begins nothing as it is', () => {
  expect(draw('-5 degrees to 40\n#1 in India, 5 ** 2')).toBe(
    '<p>-5 degrees to 40<br/>#1 in India, 5 ** 2</p>',
  )
})

it('shows code as text, so it never runs', () => {
  const drawn = draw('<script>alert(1)</script>\n- <img src=x onerror=alert(1)>\n**<b>x</b>**')
  expect(drawn).not.toMatch(/<(script|img|b)\b/)
  expect(drawn).toContain('&lt;script&gt;alert(1)&lt;/script&gt;')
})

it('reads text from Windows in the same way', () => {
  expect(draw('One\r\n\r\nTwo')).toBe('<p>One</p><p>Two</p>')
})
