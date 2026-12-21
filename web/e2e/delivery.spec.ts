import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import type { Page } from '@playwright/test'
import { becomeAdmin, COMMANDS } from './authenticator'
import { goByKeyboard } from './keyboard'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { put } from './shopper'

/** Made up: 10 pincodes that India Post does not use, in Uttar Pradesh, Ladakh, Goa and two more. */
const SAMPLE = fileURLToPath(new URL('../../infra/compose/sample-pincodes.csv', import.meta.url))
const ZONES = '/api/v1/admin/inventory/delivery-zones'

/** Runs `make pincodes` with the made-up file against the shop that the tests use, and gives what it said. */
const importSample = () =>
  execFileSync('python3', [COMMANDS, 'pincodes', SAMPLE], {
    encoding: 'utf8',
    stdio: ['ignore', 'pipe', 'pipe'],
  })

/** Says what holds for a state, as an admin does on its page. The browser must be signed in as an admin. */
async function setZone(admin: Page, state: string, form: object) {
  const answer = await admin.request.get(ZONES)
  const { items } = (await answer.json()) as { items: { state: string; version: number }[] }
  const { version } = items.find((zone) => zone.state === state)!
  await put(admin, `${ZONES}/${state}?version=${version}`, form)
}

// The shop keeps its pincodes between two runs, and the command starts a second copy of the API. So the
// first import of a new shop adds the 10 pincodes, and every one after it must change nothing, and say so.
test.beforeAll(() => {
  test.setTimeout(120_000)
  importSample()
  expect(importSample()).toContain(
    'Nothing has changed: all 10 pincodes were in the shop already as the file says.',
  )
})

test('a shopper reads how long delivery to their pincode takes, and never anything about cash on delivery', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  await setZone(admin, 'UTTAR_PRADESH', { rule: 'IN_DAYS', fewestDays: 2, mostDays: 4 })
  await setZone(admin, 'LADAKH', { rule: 'NOT_DELIVERED' })
  await setZone(admin, 'GOA', { rule: 'NOT_DECIDED' })
  await sell(admin, {
    name: `Charger ${own}`,
    modelNumber: `CH-${own}`,
    category: `Chargers ${own}`,
    brand: `Zorvex ${own}`,
    pricePaise: 149_900,
  })
  const form = page.getByRole('main').getByRole('form', { name: 'Delivery' })
  const field = form.getByLabel('Delivery to your pincode')
  const said = form.getByRole('status')
  const check = async (pincode: string) => {
    await field.fill(pincode)
    await form.getByRole('button', { name: 'Check' }).click()
  }

  await page.goto(`/p/zorvex-${own}-charger-${own}`)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Charger ${own}`)
  await expect(field).toHaveAttribute('inputmode', 'numeric')
  await expect(field).toHaveAttribute('autocomplete', 'postal-code')

  await check('999001')
  await expect(said).toHaveText('Delivery to Sample North, Uttar Pradesh in 2 to 4 days.')
  await look()

  await check('999011')
  await expect(said).toHaveText(
    'We do not deliver to Sample Hills, Ladakh yet. Try another address.',
  )

  await check('999021')
  await expect(said).toHaveText('We cannot say yet how long delivery to Sample Coast, Goa takes.')

  await check('999999')
  await expect(said).toHaveText(
    'We do not know the pincode 999999. Check it, or try another address.',
  )

  // Caught before anything is asked.
  await check('02260')
  await expect(form.getByText('A pincode has six digits and does not begin with 0.')).toBeVisible()
  await expect(field).toHaveAttribute('aria-invalid', 'true')
  await expect(field).toBeFocused()
  await look()

  // An admin changes the days, and the very next check shows them, without a new page.
  await setZone(admin, 'UTTAR_PRADESH', { rule: 'IN_DAYS', fewestDays: 3, mostDays: 3 })
  await check('999001')
  await expect(said).toHaveText('Delivery to Sample North, Uttar Pradesh in 3 days.')
  await expect(page.getByRole('main')).not.toContainText(/cash|\bCOD\b/i)

  // Nothing of it stays on the device, and the next visit asks again.
  await page.reload()
  await expect(field).toHaveValue('')
  await expect(said).toHaveText('')
  expect(await page.evaluate(() => localStorage.length + sessionStorage.length)).toBe(0)
  expect((await page.context().cookies()).map(({ name }) => name)).not.toContain('pincode')
  await admin.close()
})

test('an admin says on a page whether the shop delivers to a state, and in how many days', async ({
  page,
  look,
  browser,
  browserName,
}) => {
  test.slow()
  await becomeAdmin(page)
  // A state that no other test changes, as a new shop has it.
  await setZone(page, 'JAMMU_AND_KASHMIR', { rule: 'NOT_DECIDED' })
  const stranger = await browser.newPage()
  const estimate = async (): Promise<unknown> =>
    (await stranger.request.get('/api/v1/delivery-estimate?pincode=999041')).json() as unknown

  // From the start of the admin area, by keyboard.
  await page.goto('/admin')
  await goByKeyboard(page.getByRole('link', { name: 'Delivery areas' }).first(), browserName)
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Delivery areas')
  await expect(page.getByRole('row')).toHaveCount(37)
  const kashmir = page.getByRole('row', { name: /^Jammu and Kashmir/ })
  await expect(kashmir).toContainText('Not decided')
  await look()

  await kashmir.getByRole('link', { name: 'Jammu and Kashmir' }).click()
  await expect(page).toHaveURL(/\/admin\/delivery-areas\/jammu-and-kashmir$/)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Jammu and Kashmir')
  const choices = page.getByRole('group', { name: 'Do we deliver to Jammu and Kashmir?' })
  await expect(choices.getByRole('radio', { name: 'Not decided yet' })).toBeChecked()
  await look()

  // The fewest above the most is caught before anything is sent.
  await choices.getByRole('radio', { name: 'Yes, in a number of days' }).check()
  await page.getByLabel('Fewest days').fill('3')
  await page.getByLabel('Most days').fill('2')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(
    page.getByText(
      'Days are whole numbers from one to thirty, and the first is not more than the second.',
    ),
  ).toBeVisible()
  await expect(page.getByLabel('Most days')).toHaveAttribute('aria-invalid', 'true')
  await look()

  await page.getByLabel('Most days').fill('5')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByRole('status')).toHaveText(
    'Saved. Shoppers in Jammu and Kashmir now read that delivery takes 3 to 5 days.',
  )
  // The very next check of a shopper there shows it.
  expect(await estimate()).toEqual({
    pincode: '999041',
    outcome: 'IN_DAYS',
    district: 'Sample Valley',
    state: 'JAMMU_AND_KASHMIR',
    fewestDays: 3,
    mostDays: 5,
  })
  await look()

  await choices.getByRole('radio', { name: 'No, not yet' }).check()
  await expect(page.getByLabel('Fewest days')).toBeDisabled()
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByRole('status')).toHaveText(
    'Saved. Shoppers in Jammu and Kashmir now read that we do not deliver there yet.',
  )
  expect(await estimate()).toMatchObject({ outcome: 'NOT_DELIVERED', fewestDays: null })

  await page.getByRole('link', { name: 'Back to the delivery areas' }).click()
  await expect(kashmir).toContainText('Not delivered')
  await stranger.close()
})

test.describe('without JavaScript', () => {
  test.use({ javaScriptEnabled: false })

  test('the form says that checking needs JavaScript, and cannot be sent', async ({
    page,
    browser,
  }) => {
    test.slow()
    const own = ownLetters()
    const admin = await browser.newPage()
    await becomeAdmin(admin)
    await sell(admin, {
      name: `Cable ${own}`,
      modelNumber: `CB-${own}`,
      category: `Cables ${own}`,
      brand: `Zorvex ${own}`,
      pricePaise: 49_900,
    })
    await admin.close()

    await page.goto(`/p/zorvex-${own}-cable-${own}`)
    await expect(page.getByText('Checking delivery needs JavaScript.')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Check' })).toBeDisabled()
  })
})
