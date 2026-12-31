import { globSync, readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { channels, REFUSED, theme, type Pair } from './colours'

/**
 * Every text colour that stands on a background. Text needs a contrast of 4.5 to be easy to read,
 * and 3 when it is large (24 pixels, or 19 in bold) or not text at all, such as an outline.
 */
const PAIRS: Pair[] = [
  ['foreground', 'background'],
  ['card-foreground', 'card'],
  ['popover-foreground', 'popover'],
  ['muted-foreground', 'background'],
  ['secondary-foreground', 'secondary'],
  ['accent-foreground', 'accent'],
  ['destructive-foreground', 'destructive'],
  ['warning-foreground', 'warning'],
  ['destructive', 'background'],
  // The reason beside a heart on a card, over the picture.
  ['destructive', 'card'],
  ['primary-foreground', 'primary-dark', 'large'],
  // The teal buttons, the teal badge and the count of the cart (owner decision, 2026-12-23, #48).
  ['foreground', 'primary'],
  // The four answers of the owner's pick (owner decision, 2026-12-29, #407): links, a second line on a quiet panel,
  // the word beside a green sign, and the focus ring with its gap on every ground of the shop.
  ['secondary-foreground', 'background'],
  ['foreground', 'muted'],
  ['primary-dark', 'background', 'outline'],
  ['primary-dark', 'card', 'outline'],
  ['primary-dark', 'muted', 'outline'],
  ['primary-dark', 'secondary', 'outline'],
  // The quiet words of who sells, on its white card in the sage footer.
  ['muted-foreground', 'card'],
  // The bar with news above the header, as drawn for the owner's pick (#407, #438).
  ['background', 'foreground'],
  // The drawings and links on the white boxes of the admin's catalog, in look B (#426).
  ['secondary-foreground', 'card'],
]

const needed = (kind?: string) => (kind ? 3 : 4.5)

describe('the contrast', () => {
  it.each(PAIRS)('of %s on %s is enough', (text, background, kind) => {
    expect(contrast(text, background)).toBeGreaterThanOrEqual(needed(kind))
  })

  it.each(REFUSED)('of %s on %s is too low, and refused', (text, background, kind) => {
    const pair = [text, background]
    expect(contrast(text, background)).toBeLessThan(needed(kind))
    expect(PAIRS.map((listed) => listed.slice(0, 2))).not.toContainEqual(pair)
  })

  it('of every pair in the code is listed here', () => {
    const listed = PAIRS.map(([text, background]) => `${text} on ${background}`)
    const used = globSync('src/**/*.tsx', { exclude: (file) => file.includes('.test.') }).flatMap(
      (file) => pairsIn(readFileSync(file, 'utf8')).map((pair) => `${pair}, in ${file}`),
    )

    const refused = REFUSED.map(([text, background]) => `${text} on ${background}`)
    expect(
      used.filter((pair) => refused.includes(pair.split(',')[0]!)),
      'the owner chose another pair for these (#48, #407)',
    ).toEqual([])
    expect(used.filter((pair) => !listed.includes(pair.split(',')[0]!))).toEqual([])
  })

  // Text alone has no background in its class list, so the pairs above do not find teal or green text.
  it("of teal or green text, or a teal ring, is in no code but the shop's name in the logo", () => {
    const files = globSync(['src/**/*.ts', 'src/**/*.tsx', 'src/**/*.css'], {
      exclude: (file) => file.includes('.test.'),
    })
    const faint = facesIn(files.map((file) => [file, readFileSync(file, 'utf8')]))

    expect(faint, 'the owner chose deep teal with a line, and a word beside a sign (#407)').toEqual(
      ['text-primary, in src/components/brand/Logo.tsx'],
    )
  })

  it('of the focus ring is deep teal, two pixels away from what it marks', () => {
    const styles = readFileSync('src/styles/globals.css', 'utf8')
    const rule = /:focus-visible \{([^}]*)\}/.exec(styles)?.[1]
    expect(rule).toContain('outline: 2px solid hsl(var(--primary-dark));')
    expect(rule).toContain('outline-offset: 2px;')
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
    // Measured for the owner's pick on 2026-12-29 (#407).
    ['secondary-foreground', 'background', 7.93],
    ['foreground', 'muted', 13.72],
    ['primary-dark', 'muted', 3.22],
    ['primary-dark', 'secondary', 3.16],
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

  it('finds teal and green text and teal rings, whatever their state, and nothing else', () => {
    const code = `<b className="text-primary hover:text-success focus-visible:ring-ring outline-ring" />
      <i className="text-primary-foreground bg-primary text-primary-dark text-success-foreground" />
      /* text-primary and so on, said in a comment */`
    expect(facesIn([['a.tsx', code]])).toEqual([
      'text-primary, in a.tsx',
      'hover:text-success, in a.tsx',
      'focus-visible:ring-ring, in a.tsx',
      'outline-ring, in a.tsx',
    ])
  })
})

/** Classes that colour text teal or green, or a ring teal, in each file. */
function facesIn(files: [name: string, code: string][]): string[] {
  const faint =
    /(?<![\w-])(?:[\w-]+:)*(?:text-(?:primary|success|ring)|(?:ring|outline)-ring)(?![\w-])/g
  return files.flatMap(([name, code]) =>
    [...code.replaceAll(/\/\*[\s\S]*?\*\//g, '').matchAll(faint)].map(
      ([found]) => `${found}, in ${name}`,
    ),
  )
}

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
  const [red, green, blue] = channels(name).map((channel) =>
    channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4,
  ) as [number, number, number]
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}
