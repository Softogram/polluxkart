import { readFile } from 'node:fs/promises'
import { SHOP_NAME } from '@/lib/shop'
import { emailsTo } from './inbox'
import { expect, test } from './shop'
import { PASSWORD, becomeShopper, post } from './shopper'

/** The day in India, as the name of the file has it. */
const today = () =>
  new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Kolkata',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(new Date())

test('a shopper downloads a copy of their data, which holds what they gave and no secret', async ({
  page,
  look,
}) => {
  const email = await becomeShopper(page)
  await post(page, '/api/v1/me/addresses', {
    name: 'Priya Sharma',
    phone: '9876543210',
    line1: 'Flat 4B, Lotus Apartments',
    city: 'Pune',
    state: 'MAHARASHTRA',
    pincode: '411045',
  })
  await page.goto('/account')
  const data = page.getByRole('region', { name: 'Your data' })
  await expect(data).toContainText('We email you each time, and you can do it five times a day.')
  await look()

  const download = page.waitForEvent('download')
  await data.getByRole('button', { name: 'Download a copy of my data' }).click()
  const file = await download

  expect(file.suggestedFilename()).toBe(
    `${SHOP_NAME.toLowerCase().replaceAll(/[^a-z0-9]+/g, '-')}-my-data-${today()}.json`,
  )
  await expect(data.getByRole('status')).toHaveText('Your copy is downloading.')
  await look()
  const text = await readFile(await file.path(), 'utf8')
  const copy = JSON.parse(text) as {
    account: { email: string }
    addresses: { line1: string }[]
    agreements: { to: string }[]
    sharedWith: { company: string }[]
  }
  expect(copy.account.email).toBe(email)
  expect(copy.addresses.map(({ line1 }) => line1)).toEqual(['Flat 4B, Lotus Apartments'])
  expect(copy.agreements.map(({ to }) => to)).toEqual(['the terms and the privacy policy'])
  expect(copy.sharedWith.map(({ company }) => company)).toEqual([
    'Amazon Web Services (AWS), in Mumbai',
  ])
  expect(text).not.toContain(PASSWORD)
  // The session and the token, which open the account to whoever holds them.
  const keys = (await page.context().cookies()).filter(({ value }) => value.length >= 20)
  expect(keys.map(({ name }) => name)).toContain('__Host-pk_session')
  for (const { value } of keys) expect(text).not.toContain(value)

  // The registration's email, then the one about the copy.
  const [about] = await emailsTo(email, 2)
  expect(about!.Subject).toBe(`You downloaded a copy of your ${SHOP_NAME} data`)
  expect(about!.Text).toContain('somebody who was signed in to your account downloaded a copy')
})
