import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import { createRequire } from 'node:module'
import { beforeAll, describe, expect, it } from 'vitest'
import { compile } from 'tailwindcss'

// The first version's own files, so that nobody can change a value here without noticing.
const FIRST = new URL('../../legacy/frontend/', import.meta.url)
const firstCss = readFileSync(new URL('src/index.css', FIRST), 'utf8')
const firstTheme = firstTailwindConfig()
const css = readFileSync(new URL('../src/styles/globals.css', import.meta.url), 'utf8')

/** What Tailwind writes for a class, for example "background-color: hsl(var(--primary));". */
let styleOf: (className: string) => string | undefined

beforeAll(async () => {
  const tailwind = await compile(css, { loadStylesheet })
  styleOf = (className) => {
    const before = tailwind.build([])
    const after = tailwind.build([className])
    return after === before ? undefined : ruleFor(className, after)
  }
})

describe('the values of the theme', () => {
  it.each([':root', '.dark'])('are the same in %s', (selector) => {
    const first = variablesIn(firstCss, selector)
    const shadows = Object.keys(first).filter((name) => name.startsWith('--shadow-'))
    // Tailwind needs the shadows under names of its own, see the test of the classes.
    for (const name of shadows) delete first[name]

    expect(Object.keys(first).length).toBeGreaterThan(15)
    expect(variablesIn(css, selector)).toEqual(first)
  })
})

describe('the classes of the theme', () => {
  it.each(flat(firstTheme.colors))('bg-%s has the same colour', (name, value) => {
    expect(styleOf(`bg-${name}`)).toBe(`background-color: ${value};`)
    expect(styleOf(`text-${name}`)).toBe(`color: ${value};`)
  })

  it.each(Object.entries(firstTheme.borderRadius))('rounded-%s is as round', (name, value) => {
    expect(styleOf(`rounded-${name}`)).toBe(`border-radius: ${value};`)
  })

  it.each(Object.keys(firstTheme.boxShadow))('shadow-%s is the same shadow', (name) => {
    const value = variablesIn(firstCss, ':root')[`--shadow-${name}`]!
    // Tailwind keeps each colour replaceable: "var(--tw-shadow-color, <the colour>)".
    const written = styleOf(`shadow-${name}`)!.replace(
      /var\(--tw-shadow-color, (hsl\([^)]*\))\)/g,
      '$1',
    )
    expect(written).toContain(`--tw-shadow: ${value};`)
  })

  // The two "accordion" animations come with the first component that folds (#53).
  it.each(Object.entries(firstTheme.animation).filter(([name]) => !name.startsWith('accordion')))(
    'animate-%s moves the same way',
    (name, value) => {
      expect(styleOf(`animate-${name}`)).toBe(`animation: ${value};`)
      expect(movementIn(css, name)).toEqual(firstTheme.keyframes[name])
    },
  )

  it.each(['gradient-primary', 'gradient-accent', 'gradient-hero', 'gradient-card'])(
    '%s is the same gradient',
    (name) => {
      expect(styleOf(name)).toBe(`background: var(--${name});`)
    },
  )

  it('headings use Space Grotesk and the rest Inter', () => {
    expect(styleOf('font-heading')).toBe('font-family: var(--font-space-grotesk), sans-serif;')
    expect(styleOf('font-body')).toMatch(/^font-family: var\(--font-inter\), .*sans-serif;$/)
  })
})

describe('everything outside the theme', () => {
  it.each(['bg-white', 'text-black', 'text-gray-500', 'bg-teal-500', 'shadow-2xl', 'rounded-3xl'])(
    '%s does nothing',
    (className) => {
      expect(styleOf(className)).toBeUndefined()
    },
  )
})

interface FirstTheme {
  colors: Record<string, string | Record<string, string>>
  borderRadius: Record<string, string>
  boxShadow: Record<string, string>
  animation: Record<string, string>
  keyframes: Record<string, Record<string, Record<string, string>>>
}

function firstTailwindConfig(): FirstTheme {
  const file = { exports: {} as { theme: { extend: FirstTheme } } }
  const text = readFileSync(new URL('tailwind.config.js', FIRST), 'utf8')
  // It asks for a plugin that is not installed here and has no values of ours.
  runInNewContext(text, { module: file, require: () => ({}) })
  return file.exports.theme.extend
}

/** { primary: { DEFAULT: 'a', glow: 'b' } } becomes [['primary', 'a'], ['primary-glow', 'b']]. */
function flat(colors: FirstTheme['colors']): [string, string][] {
  return Object.entries(colors).flatMap(([name, value]): [string, string][] =>
    typeof value === 'string'
      ? [[name, value]]
      : Object.entries(value).map(([part, v]) => [
          part === 'DEFAULT' ? name : `${name}-${part}`,
          v,
        ]),
  )
}

function variablesIn(text: string, selector: string): Record<string, string> {
  const block = new RegExp(`^\\s*\\${selector} \\{(.*?)\\}`, 'ms').exec(text)?.[1] ?? ''
  return Object.fromEntries(
    [...block.matchAll(/(--[\w-]+):\s*([^;]+);/g)].map(([, name, value]) => [name!, value!]),
  )
}

/** "@keyframes x { from { opacity: 0; } }" becomes { from: { opacity: '0' } }. */
function movementIn(text: string, name: string) {
  const body =
    new RegExp(`@keyframes ${name} \\{((?:[^{}]*\\{[^{}]*\\})*)\\s*\\}`).exec(text)?.[1] ?? ''
  return Object.fromEntries(
    [...body.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(([, step, styles]) => [
      step!.trim().replace(/\s+/g, ' '),
      Object.fromEntries(
        [...styles!.matchAll(/([\w-]+):\s*([^;]+);/g)].map(([, property, value]) => [
          property!.replace(/-(\w)/g, (_, letter: string) => letter.toUpperCase()),
          value,
        ]),
      ),
    ]),
  )
}

function ruleFor(className: string, text: string): string | undefined {
  const start = text.indexOf(`.${className} {`)
  if (start < 0) return undefined
  const body = text.slice(text.indexOf('{', start) + 1, text.indexOf('}', start))
  return body.trim().replace(/\s+/g, ' ')
}

function loadStylesheet(id: string) {
  const path = createRequire(import.meta.url).resolve(`${id}/index.css`)
  return Promise.resolve({ path, base: '', content: readFileSync(path, 'utf8') })
}
