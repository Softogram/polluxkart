import { randomUUID } from 'node:crypto'
import { expect, type APIResponse, type Browser, type Page } from '@playwright/test'
import { emailsTo, newAddress, pageIn } from './inbox'

export const PASSWORD = 'monsoon over Pune'

/** Sends something to the API as this browser, without the pages. */
export const post = (page: Page, address: string, data: object = {}, type = 'application/json') =>
  send(page, 'POST', address, data, type)

export const put = (page: Page, address: string, data: object) =>
  send(page, 'PUT', address, data, 'application/json')

/** Changes a part of something, such as how many of a version the cart holds. */
export const patch = (page: Page, address: string, data: object) =>
  send(page, 'PATCH', address, data, 'application/json')

/** Deletes something, as an admin does on its page. */
export const remove = (page: Page, address: string) =>
  send(page, 'DELETE', address, {}, 'application/json')

/** A change that the shop counts once, such as a receipt of stock: with a new Idempotency-Key. */
export const postOnce = (page: Page, address: string, data: object) =>
  send(page, 'POST', address, data, 'application/json', { 'Idempotency-Key': randomUUID() })

async function send(
  page: Page,
  method: string,
  address: string,
  data: object,
  type: string,
  more: Record<string, string> = {},
): Promise<APIResponse> {
  await page.request.get('/api/v1/csrf')
  const cookies = await page.context().cookies()
  const token = cookies.find(({ name }) => name === '__Host-XSRF-TOKEN')!.value
  const headers = { 'X-XSRF-TOKEN': token, 'Content-Type': type, ...more }
  const answer = await page.request.fetch(address, { method, data, headers })
  expect(answer.ok(), address).toBe(true)
  return answer
}

/**
 * Creates an account and signs this browser in to it, without the pages. For tests that are about
 * something else, and only need somebody who is signed in. Returns the email address.
 */
export async function becomeShopper(page: Page): Promise<string> {
  const email = newAddress()
  await post(page, '/api/v1/auth/register', { email, password: PASSWORD, acceptsTerms: true })
  const [message] = await emailsTo(email)
  const secret = pageIn(message!).split('#')[1]
  await post(page, '/api/v1/auth/verify-email', { token: secret, password: PASSWORD })
  return email
}

/** Signs in on another device, which ends on the page "My account". Close it at the end of the test. */
export async function signInElsewhere(browser: Browser, email: string): Promise<Page> {
  const device = await browser.newPage()
  await device.goto('/login?next=/account')
  await device.getByLabel('Email address').fill(email)
  await device.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await device.keyboard.press('Enter')
  await expect(device.getByText(email)).toBeVisible()
  return device
}
