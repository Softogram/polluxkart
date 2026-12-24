import { test } from '../second-try'
import { dropAsANetworkChangeDoes, RAN } from './stand-in'

test.describe('a group whose setup lost a request that did not matter', () => {
  test.beforeAll(async ({ browser }, testInfo) => {
    const page = await browser.newPage()
    if (testInfo.retry === 0)
      dropAsANetworkChangeDoes(page.context(), 'https://localhost/api/v1/products')
    await page.close()
  })

  test('its test that passes', () => console.log(RAN))

  test('its test that fails for a reason of its own', () => {
    console.log(RAN)
    throw new Error('a mistake of its own')
  })
})

// The request that the other group lost excuses nothing here.
test.describe('a group whose setup failed for a reason of its own', () => {
  test.beforeAll(({}, testInfo) => {
    if (testInfo.retry === 0) throw new Error('a setup that passes only sometimes')
  })

  test('its first test', () => console.log(RAN))

  test('its second test', () => console.log(RAN))
})
