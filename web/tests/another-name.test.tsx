import { readFileSync } from 'node:fs'
import { renderToStaticMarkup as html } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { dataOf } from '@/lib/product-data'
import { GALAXY } from '@/test/product'
import { Logo } from '@/components/brand/Logo'
import { explain } from '@/lib/api/explain'
import { ApiError } from '@/lib/api/errors'
import * as preview from '@/app/opengraph-image'
import { generateMetadata } from '@/app/layout'
import robots from '@/app/robots'
import { theme } from './colours'

// What the owner's choice will do (#353): another name and another address in the setting, and nothing else.
// The check of tools/shop finds every file that would still write the old ones.
vi.mock('@/lib/shop', () => ({
  SHOP_NAME: 'Voltbay & Co',
  SHOP_NAME_IN_COLOURS: ['Voltbay & ', 'Co'],
  SHOP_ADDRESS: 'https://voltbay.example',
}))
vi.mock('next/server', () => ({ connection: async () => {} }))
vi.mock('@/styles/fonts', () => ({ fonts: '' }))

describe('with another name and address in the setting', () => {
  it('the logo writes the name, the second part in the second colour', () => {
    expect(html(<Logo />)).toContain(
      '<span class="text-foreground">Voltbay &amp; </span><span class="text-primary">Co</span>',
    )
    expect(html(<Logo showText={false} />)).toContain('aria-label="Voltbay &amp; Co"')
  })

  it('titles, descriptions and previews of links write the name', async () => {
    vi.stubEnv('SITE_PUBLIC_URL', 'https://voltbay.example')
    const metadata = await generateMetadata()

    expect(metadata.title).toEqual({
      default: 'Voltbay & Co | Electronics online in India',
      template: '%s | Voltbay & Co',
    })
    expect(metadata.description).toMatch(/^Voltbay & Co is an electronics shop/)
    expect(metadata.openGraph).toMatchObject({ siteName: 'Voltbay & Co' })
    expect(preview.alt).toBe('The Voltbay & Co logo, and the words "Electronics online in India"')
  })

  it('search engines may list the new address, and the old one no longer', async () => {
    vi.stubEnv('SITE_PUBLIC_URL', 'https://voltbay.example')
    expect(await robots()).toEqual({
      rules: { userAgent: '*', disallow: '/api/' },
      sitemap: 'https://voltbay.example/sitemap.xml',
    })

    for (const copy of ['https://staging.voltbay.example', 'https://polluxkart.com', undefined]) {
      vi.stubEnv('SITE_PUBLIC_URL', copy)
      expect(await robots()).toEqual({ rules: { userAgent: '*', disallow: '/' } })
    }
  })

  it('what search engines read of a product, and what a failure says, write the name', () => {
    const data = JSON.stringify(
      dataOf(GALAXY, GALAXY.versions[0]!, 'https://voltbay.example', true),
    )
    expect(data).toContain(' from Voltbay & Co, a family business in India.')
    expect(data).not.toMatch(/pollux/i)
    const failure = new ApiError({ code: 'service_unavailable', status: 503, requestId: null })
    expect(explain(failure)).toMatch(/^Voltbay & Co is not available/)
  })
})

describe('the preview picture of a link', () => {
  it('is a picture of its size that WhatsApp accepts', async () => {
    const answer = await preview.default()
    const picture = new DataView(await answer.arrayBuffer())

    expect(answer.headers.get('Content-Type')).toBe('image/png')
    // A PNG says its width and height at these places.
    expect([picture.getUint32(16), picture.getUint32(20)]).toEqual([1200, 630])
    expect(picture.byteLength).toBeLessThan(100_000)
  })

  // The painter cuts spaces at the ends of each part, unless it is told not to.
  it('keeps the space between two words of the name', async () => {
    const [apart, together] = [await painted('Volt ', 'Bay'), await painted('Volt', 'Bay')]
    expect(apart.equals(together)).toBe(false)
  })

  it('has the colours of the theme', () => {
    const source = readFileSync(new URL('../src/app/opengraph-image.tsx', import.meta.url), 'utf8')
    const colours = [...source.matchAll(/hsl\(([^)]*)\)/g)].map(([, values]) => values)

    expect(colours).toEqual(['foreground', 'primary'].map((name) => valuesOf(name)))
  })
})

async function painted(...name: [string, string]) {
  vi.resetModules()
  vi.doMock('@/lib/shop', () => ({ SHOP_NAME: name.join(''), SHOP_NAME_IN_COLOURS: name }))
  const { default: picture } = await import('@/app/opengraph-image')
  return Buffer.from(await (await picture()).arrayBuffer())
}

/** A colour of the theme as the picture writes it: "174, 72%, 45%". */
const valuesOf = (name: string) =>
  new RegExp(`  --${name}: ([^;]*);`).exec(theme)?.[1]!.replaceAll(' ', ', ')
