import { test } from '../second-try'
import { dropAsANetworkChangeDoes, RAN } from './stand-in'

test.describe('a group whose setup lost a request when the network changed', () => {
  test.beforeAll(async ({ browser }, testInfo) => {
    const page = await browser.newPage()
    if (testInfo.retry === 0)
      dropAsANetworkChangeDoes(page.context(), 'https://localhost/api/v1/products')
    await page.close()
    if (testInfo.retry === 0) throw new Error('the setup lost its products')
  })

  test('its first test', () => console.log(RAN))

  test('its second test', () => console.log(RAN))
})
