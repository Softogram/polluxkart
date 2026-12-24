import { test } from '../shop'
import { dropAsANetworkChangeDoes, RAN } from './stand-in'

test('a page whose request Chrome dropped when the network changed', async ({ page }, testInfo) => {
  console.log(RAN)
  await page.goto('/about')
  if (testInfo.retry === 0) {
    dropAsANetworkChangeDoes(page.context(), new URL('/api/v1/cart', page.url()).href)
    throw new Error('the page lost its cart')
  }
})

test('a page that the network spoils twice', async ({ page }) => {
  console.log(RAN)
  await page.goto('/about')
  dropAsANetworkChangeDoes(page.context(), new URL('/api/v1/cart', page.url()).href)
  throw new Error('the page lost its cart')
})

test('a second person whose request Chrome dropped', async ({ browser, page }, testInfo) => {
  console.log(RAN)
  await page.goto('/about')
  const other = await browser.newContext()
  if (testInfo.retry === 0)
    dropAsANetworkChangeDoes(other, new URL('/api/v1/cart', page.url()).href)
  await other.close()
  if (testInfo.retry === 0) throw new Error('the second person lost their cart')
})
