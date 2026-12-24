import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import * as React from 'react'
import { renderToStaticMarkup as html } from 'react-dom/server'
import ts from 'typescript'
import { describe, expect, it } from 'vitest'
import { SHOP_NAME, SHOP_NAME_IN_COLOURS } from '@/lib/shop'
import { channels } from '../../../tests/colours'
import { FORMS, Logo, LogoPicture, type Form } from './Logo'

const FirstLogo = firstVersion()
const SIZES = ['small', 'default', 'large', 'xlarge'] as const

describe('Logo', () => {
  // Only the drawing changed (#354). The sizes, the name beside it and its two colours are the first version's.
  it.each(SIZES)("keeps the first version's size and words: %s", (size) => {
    for (const showText of [true, false]) {
      const now = html(<Logo size={size} showText={showText} className="sm:flex" />)
      const first = html(<FirstLogo size={size} showText={showText} className="sm:flex" />)

      expect(withoutDrawing(now)).toBe(renamed(withoutDrawing(first)))
    }
  })

  it('draws the power p on its tile', () => {
    const shown = html(<Logo showText={false} />)

    expect(insideOf(shown)).toBe(insideOf(html(<LogoPicture form="tile" size={36} />)))
    expect(shown).toContain('viewBox="0 0 64 64"')
  })

  // The first version named its gradients, and a hidden logo in the header took the colours of the one in the
  // footer away. The power p has nothing to name.
  it("names nothing inside itself, so copies on one page cannot take each other's colours", () => {
    const page = html(
      <>
        <Logo />
        <Logo showText={false} />
        {FORMS_IN_ORDER.map((form) => (
          <LogoPicture key={form} form={form} size={32} />
        ))}
      </>,
    )

    expect(page).not.toMatch(/ id=|url\(|href=/)
  })

  it(`is read out as ${SHOP_NAME} once, with or without its text`, () => {
    expect(html(<Logo />)).toMatch(/<svg[^>]*aria-hidden="true"/)
    const alone = html(<Logo showText={false} />)
    expect(/<svg[^>]*role="img" aria-label="([^"]*)"/.exec(alone)?.[1]).toBe(escaped(SHOP_NAME))
  })
})

describe('the forms of the power p', () => {
  // The owner's choice of 2026-12-24: the tile in ink, the p in teal and the dot in lime; on white an ink p
  // with a teal dot; and one colour for the invoice.
  it.each([
    ['tile', 'foreground', 'primary', 'accent'],
    ['square', 'foreground', 'primary', 'accent'],
    ['onDark', null, 'primary', 'accent'],
    ['onWhite', null, 'foreground', 'primary'],
    ['oneColour', null, 'foreground', 'foreground'],
  ] as const)('%s takes the colours of the theme', (form, ground, p, dot) => {
    const drawn = html(<LogoPicture form={form} size={64} />)

    expect(coloursOf(drawn, 'rect', 'fill')).toEqual(ground ? [hex(ground)] : [])
    expect(coloursOf(drawn, 'path', 'stroke')).toEqual([hex(p), hex(p)])
    expect(coloursOf(drawn, 'circle', 'fill')).toEqual([hex(dot)])
  })

  it('has a test for every form', () => {
    expect(Object.keys(FORMS)).toEqual(FORMS_IN_ORDER)
  })

  it('fills the whole picture in the square form, whose corners an iPhone rounds', () => {
    const square = html(<LogoPicture form="square" size={180} />)

    expect(square).toContain('viewBox="4 4 56 56"')
    expect(square).toContain('<rect x="4" y="4" width="56" height="56" fill=')
  })
})

const FORMS_IN_ORDER: Form[] = ['tile', 'square', 'onDark', 'onWhite', 'oneColour']

/** The colour that each element of a kind takes, in the order of the drawing. */
function coloursOf(markup: string, element: string, attribute: string) {
  return [...markup.matchAll(new RegExp(`<${element} [^>]*${attribute}="([^"]+)"`, 'g'))].map(
    ([, colour]) => colour,
  )
}

/** A colour of the theme as the drawing writes it, rounded as any picture rounds it. */
function hex(name: string) {
  const parts = channels(name).map((part) => Math.round(255 * part))
  return `#${parts.map((part) => part.toString(16).padStart(2, '0')).join('')}`
}

/** What a picture holds, without the picture itself. */
const insideOf = (markup: string) => /<svg[^>]*>(.*)<\/svg>/.exec(markup)?.[1]

/** The drawing as its size alone, without the hints for screen readers, which may differ. */
function withoutDrawing(markup: string) {
  return markup
    .replace(/<svg[^>]* width="(\d+)" height="(\d+)"[^>]*>.*<\/svg>/, '<picture of $1 by $2>')
    .replace(/ (aria-hidden|aria-label|role)="[^"]*"/g, '')
}

/** As HTML writes it. */
const escaped = (text: string) => text.replaceAll('&', '&amp;')

/** With today's name in place of the first one, each part in its colour. */
function renamed(markup: string) {
  const [start = '', end = ''] = SHOP_NAME_IN_COLOURS.map(escaped)
  return markup
    .replace('>Pollux<', `>${start}<`)
    .replace(
      '<span class="text-primary">Kart</span>',
      end && `<span class="text-primary">${end}</span>`,
    )
}

function firstVersion(): typeof Logo {
  const file = new URL('../../../../legacy/frontend/src/components/brand/Logo.jsx', import.meta.url)
  const { outputText } = ts.transpileModule(readFileSync(file, 'utf8'), {
    compilerOptions: {
      jsx: ts.JsxEmit.React,
      module: ts.ModuleKind.CommonJS,
      esModuleInterop: true,
    },
  })
  const exports = {} as { default: typeof Logo }
  runInNewContext(outputText, { exports, require: () => React })
  return exports.default
}
