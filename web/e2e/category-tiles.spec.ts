import type { Locator, Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { painted } from './painter'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'
import { post, put } from './shopper'

// E1 to E3 of docs/design/test/issue-437-category-tiles.md.

const CATALOG = '/api/v1/admin/catalog'
const openMenu = (page: Page) => page.getByRole('button', { name: /^(All categories|Categories)$/ })
const menu = (page: Page) => page.getByRole('dialog', { name: 'Categories' })

/**
 * "Audio" with a picture, and "Earbuds" inside it with two products; a category with a long name, an icon and one
 * product. The browser must be signed in as an admin, and is signed out after.
 */
async function fill(page: Page) {
  const own = ownLetters()
  const names = {
    audio: `Audio ${own}`,
    earbuds: `Earbuds ${own}`,
    cables: `Chargers, cables and power banks ${own}`,
  }
  const audio = await add(page, 'categories', { name: names.audio })
  const earbuds = await add(page, 'categories', { name: names.earbuds, parent: audio })
  const cables = await add(page, 'categories', { name: names.cables })
  const brand = { id: await add(page, 'brands', { name: `Brand ${own}` }) }
  for (const [place, category] of [earbuds, earbuds, cables].entries())
    await sell(page, {
      name: `Thing ${own} ${place}`,
      modelNumber: `TH-${own}-${place}`,
      category: { id: category },
      brand,
      pricePaise: 99_900,
    })

  // Wider than high, so a part of the sage shows above and below it.
  const photo = await painted(page, 'image/jpeg', 1600, 900)
  const upload = await post(page, '/api/v1/admin/media/pictures', photo, 'image/jpeg')
  const { id: picture } = (await upload.json()) as { id: string }
  const look = async (category: string, wanted: object) => {
    const answer = await page.request.get(`${CATALOG}/categories/${category}`)
    const { version } = ((await answer.json()) as { category: { version: number } }).category
    await put(page, `${CATALOG}/categories/${category}/look?version=${version}`, wanted)
  }
  await look(audio, { icon: 'HEADPHONES', picture })
  await look(cables, { icon: 'CABLE', picture: null })
  await page.context().clearCookies()
  return names
}

/** The picture has arrived and is drawn, which a lazy one does only near the screen. */
async function shown(picture: Locator) {
  await picture.scrollIntoViewIfNeeded()
  await expect
    .poll(() => picture.evaluate((drawn: HTMLImageElement) => drawn.complete && drawn.naturalWidth))
    .toBeGreaterThan(0)
}

const isLaptop = (page: Page) => page.viewportSize()!.width >= 1024

test('a tile shows the picture or the icon and the real number, and leads to its category', async ({
  page,
  look,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  await becomeAdmin(page)
  const { audio, earbuds, cables } = await fill(page)
  const tiles = page.getByRole('region', { name: 'Shop by category' })
  const tileOf = (name: string) =>
    tiles.getByRole('listitem').filter({ has: page.getByRole('heading', { name, exact: true }) })
  // The API tells the website a moment after something was saved.
  await expect(async () => {
    await page.goto('/')
    await expect(tileOf(audio).getByText('2 products', { exact: true })).toBeVisible({ timeout: 1 })
    await expect(tileOf(cables).getByText('1 product', { exact: true })).toBeVisible({ timeout: 1 })
  }).toPass()

  // E1: the picture whole on sage, in a box of the height that the owner picked.
  const picture = tileOf(audio).locator('img')
  await shown(picture)
  expect(await picture.getAttribute('alt')).toBe('')
  const { box, fit, ground, sage } = await picture.evaluate((drawn) => {
    // The theme's sage, as the browser writes it.
    const probe = document.body.appendChild(document.createElement('div'))
    probe.style.backgroundColor = 'hsl(var(--secondary))'
    const sage = getComputedStyle(probe).backgroundColor
    probe.remove()
    // The picture is the box itself, and its padding leaves the sage around it.
    return {
      box: Math.round(drawn.getBoundingClientRect().height),
      fit: getComputedStyle(drawn).objectFit,
      ground: getComputedStyle(drawn).backgroundColor,
      sage,
    }
  })
  expect([box, fit, ground]).toEqual([isLaptop(page) ? 236 : 136, 'contain', sage])
  const drawing = tileOf(cables).locator('svg')
  await expect(drawing).toBeVisible()
  await expect(tileOf(cables).locator('img')).toHaveCount(0)
  // The icon is what the padding of its box leaves: 56 pixels on a phone, 80 on a laptop.
  expect(await drawnIn(drawing)).toEqual(isLaptop(page) ? [236, 80] : [136, 56])
  // A long name takes the lines that it needs, and nothing of it stands out of its tile.
  const long = await tileOf(cables)
    .getByRole('heading')
    .evaluate((name) => ({
      lines: Math.round(name.clientHeight / parseFloat(getComputedStyle(name).lineHeight)),
      beyond: name.scrollWidth - name.clientWidth,
    }))
  expect(long.lines).toBeGreaterThan(1)
  expect(long.beyond).toBeLessThanOrEqual(0)
  // What is inside a category stands on its tile where there is room, on a laptop.
  const chip = tileOf(audio).getByRole('link', { name: earbuds, exact: true })
  await expect(chip).toBeVisible({ visible: isLaptop(page) })
  await look()

  // Under the mouse the name gets its line. A phone has no mouse, and Tailwind draws it only where the screen
  // says that something can hover.
  if (await page.evaluate(() => matchMedia('(hover: hover)').matches)) {
    await tileOf(audio).hover()
    await expect(tileOf(audio).getByRole('link', { name: audio, exact: true })).toHaveCSS(
      'text-decoration-line',
      'underline',
    )
  }
  // A press on the picture opens the category, as one on the name: the name's link lies over the whole tile, so
  // Playwright refuses to press the picture itself, and the press comes as a person's does.
  await picture.evaluate((drawn) => drawn.scrollIntoView({ block: 'center' }))
  const middle = (await picture.boundingBox())!
  await page.mouse.click(middle.x + middle.width / 2, middle.y + middle.height / 2)
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(audio)
})

test('the menu shows each category with its picture and number, and opens what is inside, also without JavaScript', async ({
  page,
  browser,
  look,
}) => {
  test.slow()
  await becomeAdmin(page)
  const { audio, earbuds, cables } = await fill(page)
  const rowOf = (on: Page, name: string, count: string) =>
    menu(on)
      .getByRole('listitem')
      .filter({ has: on.getByRole('link', { name: `${name} ${count}`, exact: true }) })
  await expect(async () => {
    expect(await (await page.request.get('/about')).text()).toContain(cables)
  }).toPass()

  // E2: the picture, the name and the number in one link, and a button beside it.
  await page.goto('/about')
  await openMenu(page).click()
  const { width } = page.viewportSize()!
  expect(Math.round((await menu(page).boundingBox())!.width)).toBe(
    Math.round(Math.min(isLaptop(page) ? 400 : 340, (width * 11) / 12)),
  )
  const row = rowOf(page, audio, '2 products')
  const picture = row.locator('img')
  await shown(picture)
  const face = (await picture.boundingBox())!
  expect([Math.round(face.width), Math.round(face.height)]).toEqual([56, 56])
  const drawing = rowOf(page, cables, '1 product').locator('svg').first()
  await expect(drawing).toBeVisible()
  expect(await drawnIn(drawing)).toEqual([56, 28])
  const inside = menu(page).getByRole('link', { name: `${earbuds} 2 products`, exact: true })
  await expect(inside).toBeHidden()
  await look()

  // The keyboard opens it as a thumb does.
  const button = row.getByLabel(`Inside ${audio}`, { exact: true })
  await button.focus()
  await page.keyboard.press('Enter')
  await expect(inside).toBeVisible()
  await look()
  await button.click()
  await expect(inside).toBeHidden()
  await button.click()
  await inside.click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(earbuds)
  await expect(menu(page)).toBeHidden()

  // E3: the button is the browser's own, so it works before our script has come, or without it.
  const { baseURL, viewport, userAgent, isMobile, hasTouch } = test.info().project.use
  const plain = await browser.newPage({
    ...{ baseURL, viewport, userAgent, isMobile, hasTouch },
    javaScriptEnabled: false,
    ignoreHTTPSErrors: true,
  })
  await plain.goto('/about')
  await openMenu(plain).click()
  const without = menu(plain).getByRole('link', { name: `${earbuds} 2 products`, exact: true })
  await expect(without).toBeHidden()
  await rowOf(plain, audio, '2 products').getByLabel(`Inside ${audio}`, { exact: true }).click()
  await without.click()
  await expect(plain.getByRole('heading', { level: 1 })).toHaveText(earbuds)
  await plain.close()
})

/** How high a face's box is, and how high the icon that its padding leaves room for. */
const drawnIn = (drawing: Locator) =>
  drawing.evaluate((box) => {
    const { height } = box.getBoundingClientRect()
    const { paddingTop, paddingBottom } = getComputedStyle(box)
    return [height, height - parseFloat(paddingTop) - parseFloat(paddingBottom)].map(Math.round)
  })
