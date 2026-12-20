import { becomeAdmin } from './authenticator'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'

test('search engines find everything on sale, and nothing else', async ({ page, browser }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  const parent = await add(admin, 'categories', { name: `Audio ${own}` })
  const category = { id: await add(admin, 'categories', { name: `Earbuds ${own}`, parent }) }
  const brand = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  // Nothing of these is on sale.
  await add(admin, 'categories', { name: `Empty ${own}` })
  await add(admin, 'brands', { name: `Nobody ${own}` })
  const buds = await sell(admin, {
    name: `Buds ${own}`,
    modelNumber: `B-${own}`,
    category,
    brand,
    pricePaise: 100_000,
  })
  const read = async () => {
    const answer = await page.request.get('/sitemap.xml')
    expect(answer.status()).toBe(200)
    expect(answer.headers()['content-type']).toContain('xml')
    return [...(await answer.text()).matchAll(/<loc>([^<]*)<\/loc>/g)].map(
      ([, address]) => address!,
    )
  }
  const ownPaths = async () =>
    (await read()).map((address) => new URL(address).pathname).filter((path) => path.includes(own))

  // The API tells the website a moment after something was saved.
  const expected = [
    `/c/audio-${own}`,
    `/c/earbuds-${own}`,
    `/brands/zorvex-${own}`,
    `/p/zorvex-${own}-buds-${own}`,
  ]
  await expect(async () => expect(await ownPaths()).toEqual(expected)).toPass()
  for (const path of expected) expect((await page.request.get(path)).status(), path).toBe(200)

  const all = await read()
  expect(new Set(all).size).toBe(all.length)
  const kinds = all.map((address) => address.replace(/^https?:..[^/]+/, ''))
  expect(kinds.filter((path) => !/^\/($|about$|(c|brands|p)\/[a-z0-9-]+$)/.test(path))).toEqual([])
  // A browser reads it as strictly as a search engine does.
  await page.goto('/about')
  const parsed = await page.evaluate(async () => {
    const text = await (await fetch('/sitemap.xml')).text()
    const list = new DOMParser().parseFromString(text, 'application/xml')
    return { name: list.documentElement.localName, entries: list.documentElement.children.length }
  })
  expect(parsed).toEqual({ name: 'urlset', entries: all.length })

  await buds.stopSelling()
  await expect(async () => expect(await ownPaths()).toEqual([])).toPass()
  await admin.close()
})
