import { createHmac } from 'node:crypto'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import type { Page } from '@playwright/test'
import { LOGO_FOR_RAZORPAY } from '@/lib/logo-for-razorpay'
import { SHOP_NAME } from '@/lib/shop'
import { expect, test } from './shop'

// The stand-in for Razorpay of the shop under test (infra/razorpay-stand-in/), with its made-up keys.
const RAZORPAY = process.env.POLLUXKART_RAZORPAY ?? 'http://localhost:8070'
// Browsers get its script and window over HTTPS where the shop has that door, as they get Razorpay's.
const WINDOW_AT = process.env.POLLUXKART_RAZORPAY_HTTPS ?? RAZORPAY
const KEY_ID = 'rzp_test_StandInOnly000'
const KEY_SECRET = 'only-for-the-stand-in-of-razorpay'
const AUTHORIZATION = `Basic ${Buffer.from(`${KEY_ID}:${KEY_SECRET}`).toString('base64')}`

// A page at an address of its own, as the shop is to Razorpay's window. It opens the window as the
// checkout page will (#138), with the key id and the id of an order that the server created. A real
// server on this computer gives it: Chrome lets only a page from this computer load from localhost, and
// a page that the test made up would count as one from the internet.
let shop: Server
let pageAt: string

test.beforeAll(async () => {
  shop = createServer((asked, answer) => {
    const { searchParams } = new URL(asked.url ?? '/', 'http://here')
    const orderId = searchParams.get('order_id') ?? ''
    if (!/^order_[0-9A-Za-z]{14}$/.test(orderId)) return answer.writeHead(404).end()
    answer
      .writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' })
      .end(checkoutPage(orderId, searchParams.get('image')))
  })
  await new Promise<void>((listening) => shop.listen(0, '127.0.0.1', listening))
  pageAt = `http://127.0.0.1:${(shop.address() as AddressInfo).port}/checkout`
})

test.afterAll(() => new Promise<void>((closed) => shop.close(() => closed())))

interface Said {
  kind: 'paid' | 'failed' | 'dismissed'
  response?: {
    razorpay_payment_id?: string
    razorpay_order_id?: string
    razorpay_signature?: string
    error?: { code: string; reason: string; metadata: { order_id: string; payment_id: string } }
  }
}

interface Payment {
  id: string
  status: string
  method: string
  amount: number
}

async function razorpay<T>(path: string, init: RequestInit = {}): Promise<T> {
  const answer = await fetch(`${RAZORPAY}${path}`, {
    ...init,
    headers: { Authorization: AUTHORIZATION, 'Content-Type': 'application/json' },
  })
  expect(answer.status, `${path} answered`).toBe(200)
  return (await answer.json()) as T
}

const newOrder = async (amount: number) =>
  (
    await razorpay<{ id: string }>('/v1/orders', {
      method: 'POST',
      body: JSON.stringify({ amount, currency: 'INR' }),
    })
  ).id

const paymentsOf = async (orderId: string) =>
  (await razorpay<{ items: Payment[] }>(`/v1/orders/${orderId}/payments`)).items

const checkoutPage = (orderId: string, image: string | null) => `<!doctype html>
<html lang="en">
  <head>
    <meta charset="utf-8" />
    <meta name="viewport" content="width=device-width" />
    <title>Checkout</title>
    <link rel="icon" href="data:," />
    <script src="${WINDOW_AT}/v1/checkout.js"></script>
  </head>
  <body>
    <main>
      <h1>Checkout</h1>
      <button style="min-width: 44px; min-height: 44px">Pay now</button>
    </main>
    <script>
      window.said = []
      document.querySelector('button').addEventListener('click', () => {
        const checkout = new Razorpay({
          key: '${KEY_ID}',
          order_id: '${orderId}',
          name: ${JSON.stringify(SHOP_NAME)},
          image: ${JSON.stringify(image ?? undefined)},
          handler: (response) => window.said.push({ kind: 'paid', response }),
          modal: { ondismiss: () => window.said.push({ kind: 'dismissed' }) },
        })
        checkout.on('payment.failed', (response) => window.said.push({ kind: 'failed', response }))
        checkout.open()
      })
    </script>
  </body>
</html>`

async function openTheWindow(page: Page, orderId: string, image?: string) {
  await page.goto(
    `${pageAt}?${new URLSearchParams({ order_id: orderId, ...(image && { image }) })}`,
  )
  await page.getByRole('button', { name: 'Pay now' }).click()
  const paying = page.frameLocator('iframe[title="Razorpay"]')
  await expect(paying.getByRole('heading', { name: 'Not the real Razorpay' })).toBeVisible()
  return paying
}

const said = (page: Page) => page.evaluate(() => (window as unknown as { said: Said[] }).said)

test('a shopper who was declined pays on the second try, and the page gets what only Razorpay could sign', async ({
  page,
  look,
}) => {
  const orderId = await newOrder(129_900)
  const paying = await openTheWindow(page, orderId)
  // The amount is the order's, as Razorpay knows it.
  await expect(paying.getByText(`${SHOP_NAME} asks for ₹1,299.00.`)).toBeVisible()
  // Without a logo in its options, the window shows none (B2 of #378).
  await expect(paying.locator('#logo')).toBeHidden()
  await look()

  await paying.getByRole('button', { name: 'Let the bank decline it' }).click()
  await expect(paying.getByRole('status')).toContainText('Choose again, or close this window.')
  await expect.poll(() => said(page)).toHaveLength(1)
  const [failed] = await said(page)
  expect(failed?.kind).toBe('failed')
  expect(failed?.response?.error?.reason).toBe('payment_failed')
  expect(failed?.response?.error?.metadata.order_id).toBe(orderId)

  await paying.getByLabel('Card').check()
  await paying.getByRole('button', { name: 'Pay', exact: true }).click()
  await expect(page.locator('iframe[title="Razorpay"]')).toHaveCount(0)
  await expect.poll(() => said(page)).toHaveLength(2)
  const paid = (await said(page))[1]
  expect(paid?.kind).toBe('paid')
  const { razorpay_order_id, razorpay_payment_id, razorpay_signature } = paid?.response ?? {}
  expect(razorpay_order_id).toBe(orderId)
  // What the shop's server will check (#139): the order's id as it knows it, a line, the payment's id.
  const expected = createHmac('sha256', KEY_SECRET)
    .update(`${orderId}|${razorpay_payment_id}`)
    .digest('hex')
  expect(razorpay_signature).toBe(expected)

  const payments = await paymentsOf(orderId)
  expect(payments.map(({ status, method }) => `${status} ${method}`)).toEqual([
    'failed upi',
    'captured card',
  ])
  expect(payments[1]?.id).toBe(razorpay_payment_id)
  expect(payments[1]?.amount).toBe(129_900)
})

test('a shopper who leaves a UPI payment waiting, or closes the window, has not paid', async ({
  page,
}) => {
  const orderId = await newOrder(49_900)
  const paying = await openTheWindow(page, orderId)
  // A message that only claims to come from Razorpay's window, here from the page itself, is not heard.
  await page.evaluate(() =>
    window.postMessage(
      { kind: 'paid', response: { razorpay_payment_id: 'pay_AAAAAAAAAAAAAA' } },
      '*',
    ),
  )

  await paying.getByRole('button', { name: 'Leave it waiting for approval' }).click()
  await expect(paying.getByRole('status')).toHaveText(
    'Waiting for your approval in your UPI app. You may close this window.',
  )
  await expect(paying.getByRole('button', { name: 'Pay', exact: true })).toBeDisabled()
  await paying.getByRole('button', { name: 'Close' }).click()
  await expect(page.locator('iframe[title="Razorpay"]')).toHaveCount(0)
  expect(await said(page)).toEqual([{ kind: 'dismissed' }])
  expect((await paymentsOf(orderId)).map(({ status }) => status)).toEqual(['created'])

  // Escape closes it too, as it does Razorpay's own.
  await page.getByRole('button', { name: 'Pay now' }).click()
  const again = page.frameLocator('iframe[title="Razorpay"]')
  await expect(again.getByRole('button', { name: 'Close' })).toBeVisible()
  await again.getByRole('button', { name: 'Close' }).press('Escape')
  await expect(page.locator('iframe[title="Razorpay"]')).toHaveCount(0)
  expect(await said(page)).toEqual([{ kind: 'dismissed' }, { kind: 'dismissed' }])
})

test.describe('the logo of the shop', () => {
  // The address that a wrong picture is taken for has nothing.
  test.use({ expectedErrors: [/status of 404/] })

  // B2 of #378
  test('is shown when it stands inside its own address, and base64 alone is taken for an address on the page', async ({
    page,
  }) => {
    const orderId = await newOrder(49_900)
    const widthOf = (logo: ReturnType<Page['locator']>) =>
      logo.evaluate((picture: HTMLImageElement) => picture.complete && picture.naturalWidth)

    const right = (await openTheWindow(page, orderId, LOGO_FOR_RAZORPAY)).locator('#logo')
    await expect(right).toBeVisible()
    await expect(right).toHaveAttribute('src', LOGO_FOR_RAZORPAY)
    await expect.poll(() => widthOf(right)).toBe(192)

    const wrong = (await openTheWindow(page, orderId, 'iVBORw0KGgo=')).locator('#logo')
    await expect(wrong).toHaveAttribute('src', new URL('iVBORw0KGgo=', pageAt).href)
    await expect.poll(() => widthOf(wrong)).toBe(0)
  })
})
