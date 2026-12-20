import { expect, type APIResponse, type Browser, type Page } from '@playwright/test'
import { emailsTo, newAddress, pageIn } from './inbox'

export const PASSWORD = 'monsoon over Pune'

/** Sends something to the API as this browser, without the pages. */
export async function post(page: Page, address: string, data: object = {}): Promise<APIResponse> {
  await page.request.get('/api/v1/csrf')
  const cookies = await page.context().cookies()
  const token = cookies.find(({ name }) => name === '__Host-XSRF-TOKEN')!.value
  const answer = await page.request.post(address, { data, headers: { 'X-XSRF-TOKEN': token } })
  expect(answer.ok(), address).toBe(true)
  return answer
}

/**
 * Creates an account and signs this browser in to it, without the pages. For tests that are about
 * something else, and only need somebody who is signed in. Returns the email address.
 */
export async function becomeShopper(page: Page): Promise<string> {
  const email = newAddress()
  await post(page, '/api/v1/auth/register', { email, password: PASSWORD })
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
