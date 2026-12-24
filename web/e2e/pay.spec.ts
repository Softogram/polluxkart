import type { Browser, FrameLocator, Page, Response } from '@playwright/test'
import { LOGO_FOR_RAZORPAY } from '../src/lib/logo-for-razorpay'
import { SHOP_NAME } from '../src/lib/shop'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { becomeShopper, post, postOnce } from './shopper'

// Browsers get the script and window of the stand-in for Razorpay over HTTPS (infra/razorpay-stand-in/), as they
// get Razorpay's. The website's RAZORPAY_CHECKOUT names the same address.
const WINDOW_AT = process.env.POLLUXKART_RAZORPAY_HTTPS ?? 'https://localhost:8444'
const NUMBER = /[A-Z]{2}\d{4}-\d{5,}/
const PAY_PAGE = new RegExp(`/orders/${NUMBER.source}/pay$`)
const ORDER_PAGE = new RegExp(`/orders/${NUMBER.source}/confirmation$`)

// The report that somebody changed is refused, and the browser writes that down (E5 of #139).
test.use({ expectedErrors: [/status of 400/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

test('a shopper pays an order online in the window of the stand-in, after closing it once, and nobody else can', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  try {
    await placeAndPay(page, admin, look, browser)
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await admin.close()
  }
})

/** The policy for scripts and frames that the page of this answer came with. */
const policyOf = (answer: Response | null) => answer?.headers()['content-security-policy'] ?? ''

/** The Razorpay order that the window on the page was opened for. */
async function windowFor(page: Page) {
  const shown = page.locator('iframe[title="Razorpay"]')
  await expect(shown).toHaveCount(1)
  return new URL((await shown.getAttribute('src'))!).searchParams.get('order_id')
}

/** The window, a page of another address in a frame of its own, really shows the shop's logo (#378). */
async function showsTheLogo(paying: FrameLocator) {
  const logo = paying.locator('#logo')
  await expect(logo).toBeVisible()
  await expect(logo).toHaveAttribute('src', LOGO_FOR_RAZORPAY)
  await expect
    .poll(() => logo.evaluate((picture: HTMLImageElement) => picture.naturalWidth))
    .toBe(192)
}

async function placeAndPay(page: Page, admin: Page, look: () => Promise<void>, browser: Browser) {
  const own = ownLetters()
  await onlyEverywhereElse(admin, { rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 })
  const charger = await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `PY-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 999_900,
  })
  const product = await admin.request.get(`/api/v1/admin/catalog/products/${charger.id}`)
  const [sku] = ((await product.json()) as { skus: { id: string }[] }).skus
  await postOnce(admin, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })

  const shopper = await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    ...{ name: 'Priya Sharma', phone: '9876543210', line1: 'Flat 4B, Lotus', line2: '' },
    ...{ landmark: '', city: 'Sample Town', state: 'UTTAR_PRADESH', pincode: '999001' },
  })
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 2 })
  const main = page.getByRole('main')
  // Everything that the browser asks for, also from inside the window.
  const asked: string[] = []
  page.on('request', (request) => asked.push(request.url()))
  const fromTheStandIn = () => asked.filter((address) => address.startsWith(WINDOW_AT))
  const startings = () =>
    asked.filter((address) => /\/api\/v1\/orders\/[^/]+\/payments$/.test(address))

  // E3: the front page and the checkout load nothing of Razorpay's, and their policy does not name it.
  for (const path of ['/', '/checkout']) {
    const policy = policyOf(await page.goto(path))
    expect(policy, path).not.toContain(WINDOW_AT)
    expect(policy, path).not.toContain('razorpay')
  }
  const costs = main.getByRole('region', { name: 'What it costs' })
  await expect(costs).toContainText('Total₹19,998')
  await expect(main.getByRole('radio', { name: /Pay online/ })).toBeChecked()
  expect(fromTheStandIn()).toEqual([])

  // E1: "Place order" leads to the page that pays it, where the window of the stand-in asks for the order's total.
  const payPage = page.waitForResponse((answer) => PAY_PAGE.test(new URL(answer.url()).pathname))
  await costs.getByRole('button', { name: 'Place order' }).click()
  await expect(page).toHaveURL(PAY_PAGE)
  const number = NUMBER.exec(page.url())![0]
  const paying = page.frameLocator('iframe[title="Razorpay"]')
  await expect(paying.getByRole('heading', { name: 'Not the real Razorpay' })).toBeVisible()
  await expect(paying.getByText(`${SHOP_NAME} asks for ₹19,998.00.`)).toBeVisible()
  const policy = policyOf(await payPage)
  expect(policy).toMatch(new RegExp(`script-src 'self' 'nonce-[^']+' ${WINDOW_AT}(;|$)`))
  expect(policy).toContain(`frame-src ${WINDOW_AT};`)
  // B1 of #378: the logo came inside the options, and the shop's own page may show no more pictures than before.
  await showsTheLogo(paying)
  expect(policy).toContain("img-src 'self';")
  await expect(page.locator(`script[src="${WINDOW_AT}/v1/checkout.js"]`)).toHaveCount(1)
  const razorpayOrder = await windowFor(page)
  expect(razorpayOrder).toMatch(/^order_[0-9A-Za-z]{14}$/)
  expect(startings()).toHaveLength(1)
  await look()

  // E2: closed, the page says until when the order waits. "Pay" opens the window again for the same Razorpay order,
  // and asks the shop for nothing.
  await paying.getByRole('button', { name: 'Close' }).click()
  await expect(page.locator('iframe[title="Razorpay"]')).toHaveCount(0)
  const closed = page.getByRole('heading', { level: 1 })
  await expect(closed).toHaveText('You closed the payment window')
  await expect(closed).toBeFocused()
  await expect(main).toContainText('Your order waits for its payment until')
  await look()
  await main.getByRole('button', { name: 'Pay ₹19,998' }).click()
  await expect(paying.getByText(`${SHOP_NAME} asks for ₹19,998.00.`)).toBeVisible()
  await showsTheLogo(paying)
  expect(await windowFor(page)).toBe(razorpayOrder)
  expect(startings()).toHaveLength(1)

  // E1: paid, the shop checks the payment (#139), and the page of the order opens in its place, confirmed.
  await paying.getByLabel('Card').check()
  await paying.getByRole('button', { name: 'Pay', exact: true }).click()
  await expect(page).toHaveURL(ORDER_PAGE)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Thank you, your order is placed',
  )
  await expect(main).toContainText('We deliver it in 2 to 4 days.')
  await expect(main.getByRole('region', { name: 'What it costs' })).toContainText('Total₹19,998')

  // E3: the page of the order, asked for anew, loads nothing of Razorpay's either.
  asked.length = 0
  const confirmation = policyOf(await page.reload())
  expect(confirmation).not.toContain(WINDOW_AT)
  expect(confirmation).not.toContain('razorpay')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  expect(fromTheStandIn()).toEqual([])

  // Paid once, the page that pays it leads to its confirmation, and the shopper gets the email of the payment.
  await page.goto(`/orders/${number}/pay`)
  await expect(page).toHaveURL(ORDER_PAGE)
  const emails = await emailsTo(shopper, 2)
  expect(emails[0]!.Text).toContain(number)

  // E4: another shopper gets the page that pays it "not found", and nothing of the order.
  const other = await browser.newContext()
  try {
    const stranger = await other.newPage()
    await becomeShopper(stranger)
    const answer = await stranger.goto(`/orders/${number}/pay`)
    expect(answer!.status()).toBe(404)
    await expect(stranger.getByRole('main')).toContainText('We could not find this page')
    await expect(stranger.locator('body')).not.toContainText(number)
    await expect(stranger.locator('iframe[title="Razorpay"]')).toHaveCount(0)
  } finally {
    await other.close()
  }

  // E5 of #139: a report that somebody changed on its way confirms nothing, and nobody is asked to pay again.
  // The money was taken all the same, and Razorpay's own signed message confirms the order (B1 of #140).
  await post(page, '/api/v1/cart/items', { sku: sku!.id, quantity: 1 })
  await page.goto('/checkout')
  await costs.getByRole('button', { name: 'Place order' }).click()
  await expect(page).toHaveURL(PAY_PAGE)
  const second = NUMBER.exec(page.url())![0]
  await page.route('**/payments/verify', async (route) => {
    const report = route.request().postDataJSON() as { razorpaySignature: string }
    const { razorpaySignature: signed } = report
    const forged = signed.slice(0, -1) + (signed.endsWith('0') ? '1' : '0')
    await route.continue({ postData: { ...report, razorpaySignature: forged } })
  })
  await paying.getByRole('button', { name: 'Pay', exact: true }).click()
  const refused = page.getByRole('heading', { level: 1 })
  await expect(refused).toHaveText('We could not confirm this payment')
  await expect(refused).toBeFocused()
  await expect(main).toContainText('please do not pay again')
  await expect(main.getByRole('button')).toHaveCount(0)
  await look()
  await main.getByRole('link', { name: 'See your order' }).click()
  await expect(page).toHaveURL(new RegExp(`/account/orders/${second}$`))
  // The message comes by itself, and the shop asks Razorpay about it before it confirms: look again until then.
  // Each look loads the order's own page: a reload of the page that pays it would lead to its confirmation.
  const standing = main.getByRole('region', { name: `Order ${second}` })
  await expect(async () => {
    await page.goto(`/account/orders/${second}`)
    await expect(standing).toContainText('Confirmed', { timeout: 1_000 })
  }).toPass({ timeout: 20_000 })
  await expect(standing).toContainText('Paid online')
}
