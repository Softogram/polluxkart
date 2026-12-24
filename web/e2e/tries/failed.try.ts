import { createServer, type AddressInfo } from 'node:net'
import { once } from 'node:events'
import { test } from '../shop'
import { RAN } from './stand-in'

test('a page whose request the shop refused', async ({ page }) => {
  console.log(RAN)
  await page.goto('/about')
  // The shop refuses an address that it does not know, and the browser says so in its console.
  await page.evaluate(() => fetch('/api/v1/nothing-is-here'))
})

test('a page that nobody answers', async ({ page }) => {
  console.log(RAN)
  const probe = createServer().listen(0, '127.0.0.1')
  await once(probe, 'listening')
  const { port } = probe.address() as AddressInfo
  await new Promise((closed) => probe.close(closed))
  // Chrome says net::ERR_CONNECTION_REFUSED: the request failed, but not because the network changed.
  await page.goto(`http://127.0.0.1:${port}/`)
})
