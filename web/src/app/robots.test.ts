import { afterEach, describe, expect, it, vi } from 'vitest'
import { SHOP_ADDRESS } from '@/lib/shop'
import robots from './robots'

vi.mock('next/server', () => ({ connection: async () => {} }))

afterEach(() => void vi.unstubAllEnvs())

const CLOSED = { rules: { userAgent: '*', disallow: '/' } }
const host = new URL(SHOP_ADDRESS).host

describe('robots.txt, with the setting of the shop', () => {
  it('lets search engines into the real shop', async () => {
    vi.stubEnv('SITE_PUBLIC_URL', SHOP_ADDRESS)
    expect(await robots()).toEqual({
      rules: { userAgent: '*', disallow: '/api/' },
      sitemap: `${SHOP_ADDRESS}/sitemap.xml`,
    })
  })

  it.each(['http://localhost:8000', `https://staging.${host}`, `https://www.${host}`])(
    'keeps them out of %s',
    async (copy) => {
      vi.stubEnv('SITE_PUBLIC_URL', copy)
      expect(await robots()).toEqual(CLOSED)
    },
  )
})
