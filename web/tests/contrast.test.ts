import { globSync, readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

/**
 * Every text colour that stands on a background. Text needs a contrast of 4.5 to be easy to read,
 * and 3 when it is large (24 pixels, or 19 in bold) or not text at all, such as an outline.
 */
const PAIRS: [text: string, background: string, kind?: 'large' | 'outline'][] = [
  ['foreground', 'background'],
  ['card-foreground', 'card'],
  ['popover-foreground', 'popover'],
  ['muted-foreground', 'background'],
  ['secondary-foreground', 'secondary'],
  ['accent-foreground', 'accent'],
  ['destructive-foreground', 'destructive'],
  ['warning-foreground', 'warning'],
  ['destructive', 'background'],
  ['primary-foreground', 'primary-dark', 'large'],
]

/**
 * These are too faint. They are the first version's, and the owner decided on 2026-09-13 that its
 * look stays. Ticket #48 asks the owner about each of them. Never add one here without a decision.
 */
const KEPT_FOR_NOW: typeof PAIRS = [
  ['primary-foreground', 'primary'],
  ['primary', 'background'],
  ['muted-foreground', 'muted'],
  ['success-foreground', 'success'],
  ['success', 'background'],
  ['ring', 'background', 'outline'],
]

const theme = readFileSync('src/styles/globals.css', 'utf8').split('.dark {')[0]!

const needed = (kind?: string) => (kind ? 3 : 4.5)

describe('the contrast', () => {
  it.each(PAIRS)('of %s on %s is enough', (text, background, kind) => {
    expect(contrast(text, background)).toBeGreaterThanOrEqual(needed(kind))
  })

  it.each(KEPT_FOR_NOW)('of %s on %s is still too low', (text, background, kind) => {
    const ratio = contrast(text, background)
    expect(ratio, 'it is enough now, so move it to PAIRS').toBeLessThan(needed(kind))
  })

  it('of every pair in the code is listed here', () => {
    const listed = [...PAIRS, ...KEPT_FOR_NOW].map(
      ([text, background]) => `${text} on ${background}`,
    )
    const used = globSync('src/**/*.tsx', { exclude: (file) => file.includes('.test.') }).flatMap(
      (file) => pairsIn(readFileSync(file, 'utf8')).map((pair) => `${pair}, in ${file}`),
    )

    expect(used.filter((pair) => !listed.includes(pair.split(',')[0]!))).toEqual([])
  })
})

describe('the calculation', () => {
  // Measured by hand for the design system on 2026-09-13.
  it.each([
    ['foreground', 'background', 14.89],
    ['primary-foreground', 'primary', 2.15],
    ['foreground', 'primary', 6.91],
    ['primary-foreground', 'primary-dark', 3.49],
    ['muted-foreground', 'muted', 4.3],
    ['secondary-foreground', 'secondary', 7.18],
    ['success-foreground', 'success', 2.6],
    ['warning-foreground', 'warning', 8.18],
  ])('gives the known value for %s on %s', (text, background, known) => {
    expect(contrast(text, background)).toBeCloseTo(known, 2)
  })

  it('finds the pairs in a class list', () => {
    expect(
      pairsIn(`<b className="bg-primary p-2 text-sm text-foreground hover:bg-accent" />`),
    ).toEqual(['foreground on primary', 'foreground on accent'])
    expect(pairsIn('const c = `bg-card/50 text-primary-glow ${more}`')).toEqual([
      'primary-glow on card',
    ])
    expect(pairsIn('<b className="hover:bg-accent hover:text-accent-foreground" />')).toEqual([
      'accent-foreground on accent',
    ])
    expect(pairsIn('<b className="text-primary" /><i className="bg-muted" />')).toEqual([])
    expect(pairsIn('<b className="text-foreground before:bg-success" />')).toEqual([])
  })
})

/** The text and background colours that stand in one class list, for each state such as hover. */
function pairsIn(code: string): string[] {
  return [...code.matchAll(/(["'`])((?:(?!\1)[^\\])*)\1/g)].flatMap(([, , classes]) => {
    const colours = [...classes!.matchAll(/(?<![\w-])((?:[\w-]+:)*)(bg|text)-([a-z][\w-]*)/g)]
      .filter(([, , , name]) => theme.includes(`  --${name}: `))
      // These draw something of their own next to the text, and not behind it.
      .filter(([, state]) => !/\b(before|after|backdrop):/.test(state!))
      .map(([, state, kind, name]) => ({ state, kind, name }))
    const texts = colours.filter(({ kind }) => kind === 'text')
    return colours
      .filter(({ kind }) => kind === 'bg')
      .flatMap((background) => {
        const own = texts.filter(({ state }) => state === background.state)
        // "hover:bg-accent" alone changes what is behind the normal text.
        const standing = own.length ? own : texts.filter(({ state }) => !state)
        return standing.map((text) => `${text.name} on ${background.name}`)
      })
  })
}

/** The formula of WCAG 2, the standard for accessible websites. */
function contrast(text: string, background: string): number {
  const [light, dark] = [brightness(text), brightness(background)].sort((a, b) => b - a)
  return (light! + 0.05) / (dark! + 0.05)
}

function brightness(name: string): number {
  const value = new RegExp(`  --${name}: ([\\d.]+) ([\\d.]+)% ([\\d.]+)%;`).exec(theme)
  if (!value) throw new Error(`the theme has no colour called ${name}`)
  const [hue, saturation, lightness] = value.slice(1).map(Number) as [number, number, number]
  const strength = (saturation / 100) * Math.min(lightness / 100, 1 - lightness / 100)
  const [red, green, blue] = [0, 8, 4].map((offset) => {
    const step = (offset + hue / 30) % 12
    const channel = lightness / 100 - strength * Math.max(-1, Math.min(step - 3, 9 - step, 1))
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
  }) as [number, number, number]
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}
