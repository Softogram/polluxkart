import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import * as React from 'react'
import { renderToStaticMarkup as html } from 'react-dom/server'
import ts from 'typescript'
import { describe, expect, it } from 'vitest'
import { Logo } from './Logo'

const FirstLogo = firstVersion()
const SIZES = ['small', 'default', 'large', 'xlarge'] as const

describe('Logo', () => {
  it.each(SIZES)('looks exactly as in the first version: %s', (size) => {
    for (const showText of [true, false]) {
      const now = html(<Logo size={size} showText={showText} className="sm:flex" />)
      const first = html(<FirstLogo size={size} showText={showText} className="sm:flex" />)

      expect(drawing(now)).toBe(drawing(first))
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

  it('is read out as PolluxKart once, with or without its text', () => {
    expect(html(<Logo />)).toMatch(/<svg[^>]*aria-hidden="true"/)
    expect(html(<Logo showText={false} />)).toMatch(/<svg[^>]*role="img" aria-label="PolluxKart"/)
  })
})

/** Without the names of the gradients and the hints for screen readers, which may differ. */
function drawing(markup: string) {
  const names = [...markup.matchAll(/<linearGradient id="([^"]+)"/g)].map(([, id]) => id!)
  return names
    .reduce((text, name, i) => text.replaceAll(name, `gradient-${i}`), markup)
    .replace(/ (aria-hidden|aria-label|role)="[^"]*"/g, '')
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
