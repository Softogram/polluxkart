import { readFileSync } from 'node:fs'

export type Pair = [text: string, background: string, kind?: 'large' | 'outline']

/**
 * These are too faint. They are the first version's, and the owner decided on 2026-09-13 that its
 * look stays. Ticket #48 asked the owner about each of them. Never add one here without a decision.
 */
export const KEPT_FOR_NOW: Pair[] = [
  ['primary', 'background'],
  ['muted-foreground', 'muted'],
  ['success-foreground', 'success'],
  ['success', 'background'],
  ['ring', 'background', 'outline'],
]

/**
 * The owner said no to these, so neither the build nor a browser test lets them through: white on
 * our teal, where the owner chose dark text (owner decision, 2026-12-23, answering #48).
 */
export const REFUSED: Pair[] = [['primary-foreground', 'primary']]

export const theme = readFileSync(
  new URL('../src/styles/globals.css', import.meta.url),
  'utf8',
).split('.dark {')[0]!

/** Red, green and blue of a colour of the theme, each from 0 to 1. */
export function channels(name: string): [number, number, number] {
  const value = new RegExp(`  --${name}: ([\\d.]+) ([\\d.]+)% ([\\d.]+)%;`).exec(theme)
  if (!value) throw new Error(`the theme has no colour called ${name}`)
  const [hue, saturation, lightness] = value.slice(1).map(Number) as [number, number, number]
  const strength = (saturation / 100) * Math.min(lightness / 100, 1 - lightness / 100)
  return [0, 8, 4].map((offset) => {
    const step = (offset + hue / 30) % 12
    return lightness / 100 - strength * Math.max(-1, Math.min(step - 3, 9 - step, 1))
  }) as [number, number, number]
}
