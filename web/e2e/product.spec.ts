import type { Page } from '@playwright/test'
import { SHOP_NAME } from '@/lib/shop'
import { becomeAdmin } from './authenticator'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { put } from './shopper'

const TRICK = '<img src=x onerror="document.title=1"><script>document.title=1</script>'

/** Pictures that show every version. */
const OF_ALL = ['The box', 'From the side', 'From above', 'From below', 'In a hand']

let own = ''
let address = ''
let brand = { id: '' }
let admin: Page
let pocket: Awaited<ReturnType<typeof sell>>

/** A phone in two colours and two sizes. Nobody can buy the green one with 128 GB. */
test.beforeAll(async ({ browser }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  own = ownLetters()
  address = `/p/zorvex-${own}-pocket-${own}`
  admin = await browser.newPage()
  await becomeAdmin(admin)
  const category = { id: await add(admin, 'categories', { name: `Phones ${own}` }) }
  brand = { id: await add(admin, 'brands', { name: `Zorvex ${own}` }) }
  const field = (label: string, more: object) =>
    add(admin, `categories/${category.id}/fields`, {
      ...{ kind: 'CHOICE', label, group: 'Body', unit: null, choices: [] },
      ...{ filterable: true, comparable: true, variant: false, ...more },
    })
  const colour = await field('Colour', { choices: ['Black', 'Green'], variant: true })
  const storage = await field('Storage', { choices: ['128 GB', '256 GB'], variant: true })
  const size = await field('Display size', { kind: 'NUMBER', unit: 'inches' })
  await field('Waterproof', { kind: 'YES_NO' })
  const version = (inColour: string, inSize: string, pricePaise: number) => ({
    options: { [colour]: inColour, [storage]: inSize },
    pricePaise,
  })
  pocket = await sell(admin, {
    name: `Pocket ${own}`,
    modelNumber: `PK-${own}`,
    category,
    brand,
    pricePaise: 999_900,
    description: `A small phone.\n\n- Two cameras\n- ${TRICK}`,
    specifications: [{ field: size, number: 6.1 }],
    versions: [
      version('Black', '128 GB', 999_900),
      version('Black', '256 GB', 1_199_900),
      version('Green', '256 GB', 1_249_900),
    ],
    pictures: [
      ...OF_ALL.map((alt) => ({ alt })),
      { alt: 'In black', field: colour, value: 'Black' },
      { alt: 'In green', field: colour, value: 'Green' },
    ],
  })
})

const main = (page: Page) => page.getByRole('main')
/** The region that says what the version costs, and not the one beside the heart, which never holds a price. */
const price = (page: Page) => main(page).getByRole('status').filter({ hasText: '₹' }).first()
const choice = (page: Page, of: string, name: string) =>
  main(page).getByRole('group', { name: of }).getByRole('link', { name })
const pictures = (page: Page) =>
  main(page)
    .getByRole('list', { name: 'Pictures' })
    .getByRole('img')
    .evaluateAll((all) => all.map((picture) => (picture as HTMLImageElement).alt))

test('a shopper finds the version they looked for, and chooses another one', async ({
  page,
  look,
}) => {
  await page.goto(`/c/phones-${own}?spec=colour:Green`)
  await expect(page.getByRole('article')).toContainText('₹12,499')
  await page
    .getByRole('article')
    .getByRole('link', { name: `Pocket ${own}` })
    .click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Pocket ${own}`)
  await expect(page).toHaveURL(`${address}?spec=colour%3AGreen`)
  await expect(price(page)).toContainText('₹12,499')
  expect(await pictures(page)).toEqual(['In green', ...OF_ALL])
  await expect(main(page)).toContainText('Acme, 1 Example Road, Pune 411001')
  // On a phone too, somebody sees what it costs before the first swipe.
  await expect(price(page)).toBeInViewport()
  // What an admin typed stands there, and did nothing.
  await expect(main(page).getByRole('listitem').filter({ hasText: 'onerror' })).toBeVisible()
  await expect(page).toHaveTitle(`Zorvex ${own} Pocket ${own} | ${SHOP_NAME}`)
  await look()

  await expect(choice(page, 'Storage', '128 GB')).toContainText('with Black')
  // With the keyboard, somebody goes on from where they were.
  await choice(page, 'Colour', 'Black').press('Enter')
  await expect(price(page)).toContainText('₹11,999')
  await expect(choice(page, 'Colour', 'Black')).toBeFocused()
  await expect(choice(page, 'Storage', '256 GB')).toHaveAttribute('aria-current', 'true')
  expect(await pictures(page)).toEqual(['In black', ...OF_ALL])
  await choice(page, 'Storage', '128 GB').click()
  await expect(price(page)).toContainText('₹9,999')
  await expect(page).toHaveURL(`${address}?spec=colour%3ABlack&spec=storage%3A128+GB`)
  await look()

  // Choosing is one page in the history, so one step leads back to the list.
  await page.goBack()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Phones ${own}`)
})

test('the keyboard is enough to look at the pictures', async ({ page, look }) => {
  await page.goto(address)
  const first = page.getByRole('link', { name: 'Show larger: In black' })
  const dialog = page.getByRole('dialog')
  await expect(first).toBeVisible()

  // Only our script opens the large one, and it needs a moment to arrive.
  await expect(async () => {
    await first.press('Enter')
    await expect(dialog).toBeVisible({ timeout: 1000 })
  }).toPass()
  await expect(dialog.getByRole('button', { name: 'Close' })).toBeFocused()
  await expect(dialog.getByRole('status')).toHaveText('In black')
  await look()
  await dialog.getByRole('button', { name: 'The next picture' }).press('Enter')
  await expect(dialog.getByRole('status')).toHaveText('The box')
  await expect(dialog.getByText('2 of 6')).toBeVisible()

  await page.keyboard.press('Escape')
  await expect(dialog).toBeHidden()
  await expect(first).toBeFocused()
})

test.describe('without JavaScript', () => {
  test.use({ javaScriptEnabled: false })

  test('a shopper can still choose a version', async ({ page }) => {
    await page.goto(address)
    await expect(price(page)).toContainText('₹9,999')
    await choice(page, 'Colour', 'Green').click()

    await expect(price(page)).toContainText('₹12,499')
    expect(await pictures(page)).toEqual(['In green', ...OF_ALL])
  })
})

/** They ask for the page once, run no script, and read only its text. */
test('WhatsApp and search engines get the photo and the price of the version', async ({ page }) => {
  const green = `${address}?spec=colour:Green&spec=storage:256+GB`
  const html = await (await page.request.get(green)).text()

  const picture = /<meta property="og:image" content="([^"]*)"/.exec(html)![1]!
  const answer = await page.request.get(new URL(picture).pathname)
  expect(answer.headers()['content-type']).toBe('image/jpeg')
  expect((await answer.body()).byteLength).toBeLessThan(300_000)
  await page.goto(address)
  const size = await page.evaluate(async (src) => {
    const image = new Image()
    image.src = src
    await image.decode()
    return [image.naturalWidth, image.naturalHeight]
  }, new URL(picture).pathname)
  expect(size).toEqual([1200, 630])

  const [, text] = /<script type="application\/ld\+json">(.*?)<\/script>/s.exec(html)!
  const [product, path] = (JSON.parse(text!) as { '@graph': Record<string, object>[] })['@graph']
  expect(product).toMatchObject({
    name: `Zorvex ${own} Pocket ${own}`,
    offers: { price: '12499.00', priceCurrency: 'INR' },
  })
  expect(path!.itemListElement).toHaveLength(2)
})

/** The last one, because it changes what the others look at. */
test('a new price and a new name stand there at once, and a product that is gone is not found', async ({
  page,
}) => {
  await page.goto(address)
  await expect(price(page)).toContainText('₹9,999')

  // The page is kept. The API tells the website a moment after something was saved.
  await pocket.changePrice(899_900)
  await put(admin, `/api/v1/admin/catalog/brands/${brand.id}?version=0`, { name: `Zorvo ${own}` })
  await expect(async () => {
    await page.goto(address)
    expect(await main(page).textContent()).toContain('₹8,999')
    expect(await main(page).textContent()).toContain(`Zorvo ${own}`)
  }).toPass()

  await pocket.stopSelling()
  await admin.close()
  await expect(async () => {
    expect((await page.request.get(address)).status()).toBe(404)
  }).toPass()
})
