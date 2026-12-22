import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import * as React from 'react'
import { renderToStaticMarkup as html } from 'react-dom/server'
import ts from 'typescript'
import { describe, expect, it } from 'vitest'
import { SHOP_NAME, SHOP_NAME_IN_COLOURS } from '@/lib/shop'
import { Logo } from './Logo'

const FirstLogo = firstVersion()
const SIZES = ['small', 'default', 'large', 'xlarge'] as const

describe('Logo', () => {
  it.each(SIZES)('looks exactly as in the first version: %s', (size) => {
    for (const showText of [true, false]) {
      const now = html(<Logo size={size} showText={showText} className="sm:flex" />)
      const first = html(<FirstLogo size={size} showText={showText} className="sm:flex" />)

      expect(drawing(now)).toBe(renamed(drawing(first)))
    }
  })

  // With shared names, a hidden logo in the header took the colours of the one in the footer away.
  it('has colours of its own when it is on a page twice', () => {
    const logos = html(
      <>
        <Logo />
        <Logo />
      </>,
    )
      .split('<svg')
      .slice(1)
    const [first, second] = logos.map((svg) => {
      const defined = [...svg.matchAll(/<linearGradient id="([^"]+)"/g)].map(([, id]) => id)
      const used = [...svg.matchAll(/url\(#([^)]+)\)/g)].map(([, id]) => id)
      expect(new Set(used)).toEqual(new Set(defined))
      return defined as string[]
    })

    expect(first).toHaveLength(3)
    expect(new Set([...first!, ...second!]).size).toBe(6)
    for (const id of first!) expect(id).toMatch(/^[\w-]+$/)
  })

  it(`is read out as ${SHOP_NAME} once, with or without its text`, () => {
    expect(html(<Logo />)).toMatch(/<svg[^>]*aria-hidden="true"/)
    const alone = html(<Logo showText={false} />)
    expect(/<svg[^>]*role="img" aria-label="([^"]*)"/.exec(alone)?.[1]).toBe(escaped(SHOP_NAME))
  })
})

/** Without the names of the gradients and the hints for screen readers, which may differ. */
function drawing(markup: string) {
  const names = [...markup.matchAll(/<linearGradient id="([^"]+)"/g)].map(([, id]) => id!)
  return names
    .reduce((text, name, i) => text.replaceAll(name, `gradient-${i}`), markup)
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
