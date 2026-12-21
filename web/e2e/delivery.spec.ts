import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import type { Page } from '@playwright/test'
import { becomeAdmin, COMMANDS } from './authenticator'
import { goByKeyboard } from './keyboard'
import { ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { post, put, remove } from './shopper'

/**
 * Made up: 10 pincodes that India Post does not use, in Uttar Pradesh, Ladakh, Goa and two more, with
 * points that are no real places. A circle of 15 km around 26.8, 80.9 covers 999001 (3 km away) and
 * 999002 (12 km), but not 999003 (45 km). 999042 has no point.
 */
const SAMPLE = fileURLToPath(new URL('../../infra/compose/sample-pincodes.csv', import.meta.url))
const AREAS = '/api/v1/admin/inventory/delivery-areas'

interface Listed {
  id: string
  name: string
  everywhereElse: boolean
  version: number
}

/** Runs `make pincodes` with the made-up file against the shop that the tests use, and gives what it said. */
const importSample = () =>
  execFileSync('python3', [COMMANDS, 'pincodes', SAMPLE], {
    encoding: 'utf8',
    stdio: ['ignore', 'pipe', 'pipe'],
  })

const areasOf = async (admin: Page) =>
  ((await (await admin.request.get(AREAS)).json()) as { items: Listed[] }).items

/** As a new shop has it: Everywhere else alone, and not decided. The browser must be an admin's. */
async function startAfresh(admin: Page) {
  for (const area of await areasOf(admin)) {
    if (!area.everywhereElse) await remove(admin, `${AREAS}/${area.id}?version=${area.version}`)
  }
  await setEverywhereElse(admin, { rule: 'NOT_DECIDED' })
}

async function setEverywhereElse(admin: Page, promise: object) {
  const rest = (await areasOf(admin)).find((area) => area.everywhereElse)!
  await put(admin, `${AREAS}/${rest.id}?version=${rest.version}`, {
    name: 'Everywhere else',
    parts: NOTHING,
    cashOnDelivery: false,
    ...promise,
  })
}

const NOTHING = { states: [], districts: [], pincodes: [], circles: [] }
const addArea = (admin: Page, name: string, parts: object, promise: object) =>
  post(admin, AREAS, {
    name,
    parts: { ...NOTHING, ...parts },
    cashOnDelivery: false,
    ...promise,
  })

// The shop keeps its pincodes between two runs, and the command starts a second copy of the API. So the
// first import of a new shop adds the 10 pincodes, and every one after it must change nothing, and say so.
test.beforeAll(() => {
  test.setTimeout(120_000)
  importSample()
  const said = importSample()
  expect(said).toContain(
    'Nothing has changed: all 10 pincodes were in the shop already as the file says.',
  )
  expect(said).toContain('1 pincode has no point, so no circle covers it.')
})

test('a shopper reads the days of the first area that covers their pincode, and Cash on Delivery only there', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const admin = await browser.newPage()
  await becomeAdmin(admin)
  await startAfresh(admin)
  await setEverywhereElse(admin, { rule: 'IN_DAYS', fewestDays: 5, mostDays: 7 })
  await addArea(
    admin,
    'Sample city',
    { circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 15_000 }] },
    { rule: 'IN_DAYS', fewestDays: 2, mostDays: 2, cashOnDelivery: true },
  )
  await addArea(admin, 'Ladakh', { states: ['LADAKH'] }, { rule: 'NOT_DELIVERED' })
  await addArea(admin, 'Goa', { states: ['GOA'] }, { rule: 'NOT_DECIDED' })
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
  // Nothing is promised before a pincode is checked.
  await expect(page.getByRole('main')).not.toContainText(/cash|\bCOD\b/i)

  await check('999001')
  await expect(said).toHaveText(
    'Delivery to Sample North, Uttar Pradesh in 2 days.Cash on Delivery is available.',
  )
  await expect(said.getByText('Cash on Delivery is available.')).toBeVisible()
  await look()

  // Outside the circle, Everywhere else answers, and offers no cash.
  await check('999003')
  await expect(said).toHaveText('Delivery to Sample South, Uttar Pradesh in 5 to 7 days.')

  await check('999011')
  await expect(said).toHaveText(
    'We do not deliver to Sample Hills, Ladakh yet. Try another address.',
  )

  await check('999021')
  await expect(said).toHaveText('We cannot say yet how long delivery to Sample Coast, Goa takes.')

  // No point, so no circle covers it.
  await check('999042')
  await expect(said).toHaveText('Delivery to Sample Valley, Jammu and Kashmir in 5 to 7 days.')

  await check('999999')
  await expect(said).toHaveText(
    'We do not know the pincode 999999. Check it, or try another address.',
  )

  // Caught before anything is asked.
  await check('02260')
  await expect(form.getByText('A pincode has six digits and does not begin with 0.')).toBeVisible()
  await expect(field).toHaveAttribute('aria-invalid', 'true')
  await expect(field).toBeFocused()
  await expect(said).toHaveText('')
  await look()

  // An admin switches Cash on Delivery off, and the very next check shows it, without a new page.
  const city = (await areasOf(admin)).find((area) => area.name === 'Sample city')!
  await put(admin, `${AREAS}/${city.id}?version=${city.version}`, {
    name: 'Sample city',
    parts: { ...NOTHING, circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 15_000 }] },
    rule: 'IN_DAYS',
    fewestDays: 3,
    mostDays: 3,
    cashOnDelivery: false,
  })
  await check('999002')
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

test('an admin adds a circle and a list of pincodes, sees what moves before saving, and orders them', async ({
  page,
  look,
  browser,
  browserName,
}) => {
  test.slow()
  await becomeAdmin(page)
  await startAfresh(page)
  const stranger = await browser.newPage()
  const estimate = async (pincode: string): Promise<unknown> =>
    (await stranger.request.get(`/api/v1/delivery-estimate?pincode=${pincode}`)).json() as unknown
  const checkBox = page.getByRole('form', { name: 'Check a pincode' })
  const checked = page.getByRole('region', { name: 'Check a pincode' }).getByRole('status')
  const checkPincode = async (pincode: string) => {
    await checkBox.getByLabel('Pincode').fill(pincode)
    await checkBox.getByRole('button', { name: 'Check' }).click()
  }
  const areas = page.getByRole('main').locator('ol > li')

  // From the start of the admin area, by keyboard.
  await page.goto('/admin')
  await goByKeyboard(page.getByRole('link', { name: 'Delivery areas' }).first(), browserName)
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Delivery areas')
  await expect(
    page.getByText('There is no area yet. Everywhere else is not decided yet.'),
  ).toBeVisible()
  await expect(areas).toHaveCount(1)
  await expect(areas.first()).toContainText('Everywhere else')
  await expect(areas.first()).toContainText('Always last')
  await checkPincode('999001')
  await expect(checked).toContainText('Everywhere else answers, because no area covers it.')
  await look()

  // A circle of 15 km around a point, with two days and Cash on Delivery.
  await page.getByRole('link', { name: 'Add an area' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Add a delivery area')
  await page.getByLabel('Name').fill('Sample city')
  await page.getByRole('button', { name: 'Add a circle' }).click()
  await page.getByLabel('Middle point').fill('26.8, 80.9')
  await page.getByLabel('Radius in km').fill('15')
  await page.getByRole('radio', { name: 'Yes, in a number of days' }).check()
  await page.getByLabel('Fewest days').fill('2')
  await page.getByLabel('Most days').fill('2')
  await page.getByRole('checkbox', { name: 'Offer Cash on Delivery here' }).check()
  await expect(page.getByRole('button', { name: 'Add the area' })).toHaveCount(0)
  await page.getByRole('button', { name: 'Show what changes' }).click()
  const preview = page.getByRole('main').getByRole('status')
  await expect(preview).toContainText(
    '2 pincodes move from Everywhere else to Sample city: 999001 and 999002.',
  )
  await expect(preview).toContainText('Sample city would answer for 2 pincodes.')
  await look()
  await page.getByRole('button', { name: 'Add the area' }).click()

  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Delivery areas')
  await expect(areas).toHaveCount(2)
  await expect(areas.first()).toContainText('1.Sample city2 daysCash on Delivery')
  await expect(areas.first()).toContainText('Covers 1 circle.')
  expect(await estimate('999001')).toEqual({
    pincode: '999001',
    outcome: 'IN_DAYS',
    district: 'Sample North',
    state: 'UTTAR_PRADESH',
    fewestDays: 2,
    mostDays: 2,
    cashOnDelivery: true,
  })
  await checkPincode('999001')
  await expect(checked).toContainText(
    'Sample city answers, because the pincode is 3 km from the middle of its circle of 15 km.',
  )
  await expect(checked).toContainText(
    'Shoppers read: Delivery to Sample North, Uttar Pradesh in 2 days. Cash on Delivery is available.',
  )

  // A courier's list, last, which names a pincode of the circle too.
  await page.getByRole('link', { name: 'Add an area' }).click()
  await page.getByLabel('Name').fill('Courier list')
  await page.getByLabel(/^Pincodes/).fill('999003, 999001')
  await page.getByRole('radio', { name: 'Yes, in a number of days' }).check()
  await page.getByLabel('Fewest days').fill('4')
  await page.getByLabel('Most days').fill('4')
  await page.getByRole('radio', { name: 'Last, just above Everywhere else' }).check()
  await page.getByRole('button', { name: 'Show what changes' }).click()
  await expect(preview).toContainText(
    '1 pincode moves from Everywhere else to Courier list: 999003.',
  )
  // Any change asks again.
  await page.getByLabel('Most days').fill('5')
  await expect(page.getByRole('button', { name: 'Add the area' })).toHaveCount(0)
  await page.getByRole('button', { name: 'Show what changes' }).click()
  await page.getByRole('button', { name: 'Add the area' }).click()

  await expect(areas).toHaveCount(3)
  await expect(areas.nth(1)).toContainText('2.Courier list4 to 5 days')
  await expect(areas.nth(1)).toContainText(
    'Answers for 1 pincode. 1 more that it covers answers to areas higher in the list.',
  )
  await look()

  // Moved above the circle, its list answers for 999001 now.
  await page.getByRole('button', { name: 'Move up Courier list' }).click()
  await expect(page.getByText('Courier list is one place higher now.')).toBeVisible()
  await expect(areas.first()).toContainText('1.Courier list')
  await expect(
    page.getByRole('heading', { name: 'The areas, in the order in which they answer' }),
  ).toBeFocused()
  expect(await estimate('999001')).toMatchObject({ fewestDays: 4, cashOnDelivery: false })
  await checkPincode('999001')
  await expect(checked).toContainText(
    'Courier list answers, because its list of pincodes names it.',
  )
  await expect(checked).toContainText('Lower in the list, Sample city covers it too.')
  await look()

  // Everywhere else is saved at once.
  await areas.last().getByRole('link', { name: 'Everywhere else' }).click()
  await page.getByRole('radio', { name: 'No, not yet' }).check()
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByText(/Everywhere else is not delivered to\.$/)).toBeVisible()
  expect(await estimate('999011')).toMatchObject({
    outcome: 'NOT_DELIVERED',
    cashOnDelivery: false,
  })

  // Deleting says where each pincode goes.
  await areas.first().getByRole('link', { name: 'Courier list' }).click()
  await page.getByRole('button', { name: 'Delete the area' }).click()
  const dialog = page.getByRole('alertdialog', { name: 'Delete Courier list?' })
  await expect(dialog).toContainText(
    '1 pincode moves from Courier list to Everywhere else: 999003.',
  )
  await expect(dialog).toContainText('1 pincode moves from Courier list to Sample city: 999001.')
  await look()
  await dialog.getByRole('button', { name: 'Delete the area' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Delivery areas')
  await expect(areas).toHaveCount(2)
  expect(await estimate('999001')).toMatchObject({ fewestDays: 2, cashOnDelivery: true })
  await stranger.close()
})

test.describe('on a phone', () => {
  test.use({ viewport: { width: 360, height: 740 } })

  test('an admin covers a whole state and a district, and the page fits the screen', async ({
    page,
    look,
  }) => {
    test.slow()
    await becomeAdmin(page)
    await startAfresh(page)

    await page.goto('/admin/delivery-areas/new')
    await page.getByLabel('Name').fill('Coast')
    await page.getByText('Whole states (0 chosen)').click()
    await page.getByRole('checkbox', { name: 'Goa (2 pincodes)' }).check()
    await page.getByLabel('State of the district').selectOption('LADAKH')
    await page.getByRole('checkbox', { name: 'Sample Hills (2 pincodes)' }).check()
    await expect(page.getByRole('list', { name: 'Chosen districts' })).toHaveText(
      /^Sample Hills, LadakhRemove/,
    )
    await page.getByRole('radio', { name: 'Yes, in a number of days' }).check()
    await page.getByLabel('Fewest days').fill('3')
    await page.getByLabel('Most days').fill('3')
    await page.getByRole('button', { name: 'Show what changes' }).click()
    await expect(page.getByRole('main').getByRole('status')).toContainText(
      '4 pincodes move from Everywhere else to Coast: 999011, 999012, 999021 and 999022.',
    )
    await look()
    await page.getByRole('button', { name: 'Add the area' }).click()

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Delivery areas')
    await expect(page.getByRole('main').locator('ol > li').first()).toContainText(
      'Covers 1 state and 1 district.',
    )
    await look()
  })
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
