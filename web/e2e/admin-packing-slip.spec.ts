import type { Page } from '@playwright/test'
import { importSample, onlyEverywhereElse, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { onSale, ordered } from './orders'
import { add, ownLetters, sell } from './shelf'
import { errorsOf, expect, test } from './shop'
import { postOnce } from './shopper'

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

const slipOf = (page: Page) => page.getByRole('region', { name: 'The slip' })

/** The row B1 of docs/design/test/issue-454-packing-slip.md. */
test('an admin prints the packing slip of an order from its page, with the address and what goes in the box, and no price', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  // A context of its own, because axe looks only at pages of one.
  const context = await browser.newContext()
  const shopper = await context.newPage()
  const errors = errorsOf(shopper)
  await becomeAdmin(page)
  try {
    const own = ownLetters()
    const sku = await onSale(page, own)
    const { number } = await ordered(shopper, sku)
    const address = `/admin/orders/${number}/packing-slip`

    await page.goto(`/admin/orders/${number}`)
    const main = page.getByRole('main')
    const next = main.getByRole('region', { name: 'Next step' })
    await expect(next).toContainText('Pack it')
    // A link under the step, which leaves its button the only one of the box.
    await expect(next.getByRole('button')).toHaveText(['Mark as packed'])
    await look()
    await next.getByRole('link', { name: 'Print the packing slip' }).click()

    await expect(page).toHaveURL(address)
    await expect(page).toHaveTitle(/^Packing slip \| /)
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Packing slip')
    const slip = slipOf(page)
    await expect(slip).toContainText(`Order ${number}`)
    await expect(slip.locator('address > span')).toHaveText([
      'Priya Sharma',
      'Flat 4B, Lotus',
      'Sample Town 999001',
      'Uttar Pradesh',
      'Phone 98765 43210',
    ])
    await expect(slip.getByRole('row').nth(1).getByRole('cell')).toHaveText([
      '',
      `Zorvex ${own}Charger ${own}`,
      '1',
    ])
    await expect(slip).toContainText('1 item')
    // The charger costs ₹9,999, in cash.
    expect(await main.textContent()).not.toMatch(/₹|9,999|cash|total|gst|tax/i)
    // It is never wider than a phone.
    expect(await slip.evaluate((sheet) => sheet.scrollWidth - sheet.clientWidth)).toBe(0)
    await look()

    // The button opens the browser's own print window, which a test cannot see: it stands in for it.
    await page.evaluate(() => {
      window.print = () => void (document.body.dataset.printed = 'yes')
    })
    await page.getByRole('button', { name: 'Print it' }).click()
    await expect(page.locator('body')).toHaveAttribute('data-printed', 'yes')

    // On paper: the slip alone, over the whole width between the margins.
    await page.emulateMedia({ media: 'print' })
    await expect(page.getByRole('heading', { level: 1 })).toBeHidden()
    await expect(page.getByRole('button', { name: 'Print it' })).toBeHidden()
    await expect(page.getByRole('link', { name: 'Back to the order' })).toBeHidden()
    await expect(page.getByRole('navigation', { name: 'Admin' })).toBeHidden()
    await expect(page.getByRole('button', { name: 'Admin menu' })).toBeHidden()
    await expect(slip).toBeVisible()
    const paper = (await main.boundingBox())!
    const sheet = (await slip.boundingBox())!
    expect([sheet.x, sheet.width]).toEqual([paper.x, paper.width])
    await page.emulateMedia({ media: null })

    // Packed, it waits for the courier: the link is still in the box of the next step.
    await page.getByRole('link', { name: 'Back to the order' }).click()
    await expect(page).toHaveURL(`/admin/orders/${number}`)
    await postOnce(page, `/api/v1/admin/orders/${number}/packing`, { from: 'CONFIRMED' })
    await page.reload()
    await expect(next).toContainText('Give it to the courier, and ship it')
    await expect(next.getByRole('link', { name: 'Print the packing slip' })).toHaveAttribute(
      'href',
      address,
    )

    // The shopper who ordered it finds no such page.
    const answer = await shopper.goto(address)
    expect(answer!.status()).toBe(404)
    await expect(shopper.getByRole('main')).toContainText('We could not find this page')
    await expect(slipOf(shopper)).toHaveCount(0)
    // The browser writes down the answer "not found" of the page itself.
    expect(errors.filter((error) => !/status of 404/.test(error))).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})

/** B2: the acceptance of the ticket, "fits one A4 for up to 10 lines". */
test('an order of 10 lines, each name on two lines, fits one A4 sheet', async ({
  page,
  browser,
  browserName,
}) => {
  test.slow()
  const shopper = await browser.newPage()
  await becomeAdmin(page)
  try {
    const own = ownLetters()
    await onlyEverywhereElse(page, {
      rule: 'IN_DAYS',
      fewestDays: 2,
      mostDays: 4,
      cashOnDelivery: true,
    })
    const category = { id: await add(page, 'categories', { name: `Cables ${own}` }) }
    const brand = { id: await add(page, 'brands', { name: `Zorvex ${own}` }) }
    const skus: string[] = []
    for (let place = 1; place <= 10; place++) {
      const cable = await sell(page, {
        // Long enough to take two lines on paper, as a long name does.
        name: `Braided USB-C cable ${place} of ${own}, two metres long, with a wall plug for India`,
        modelNumber: `UC-${own}-${place}`,
        category,
        brand,
        pricePaise: 50_000,
      })
      const read = await page.request.get(`/api/v1/admin/catalog/products/${cable.id}`)
      const [sku] = ((await read.json()) as { skus: { id: string }[] }).skus
      await postOnce(page, `/api/v1/admin/inventory/stock/${sku!.id}/receipts`, { quantity: 5 })
      skus.push(sku!.id)
    }
    const { number } = await ordered(shopper, ...skus)

    await page.goto(`/admin/orders/${number}/packing-slip`)
    const slip = slipOf(page)
    await expect(slip.getByRole('row')).toHaveCount(11)
    await expect(slip).toContainText('10 items')
    await page.evaluate(() => document.fonts.ready)

    // As large as an A4 sheet inside its margins of 12 mm, at 96 pixels an inch: 186 by 273 mm. Every name takes two
    // lines there, and the whole slip fits without a scroll.
    const screen = page.viewportSize()!
    await page.setViewportSize({ width: 703, height: 1032 })
    await page.emulateMedia({ media: 'print' })
    const lines = slip.getByRole('row').filter({ hasNot: page.getByRole('columnheader') })
    await expect(lines).toHaveCount(10)
    for (const line of await lines.all())
      expect((await line.boundingBox())!.height).toBeGreaterThan(44)
    expect(await page.evaluate(() => document.documentElement.scrollHeight)).toBe(1032)
    await page.emulateMedia({ media: null })
    await page.setViewportSize(screen)

    // Chromium alone makes a PDF, as its window "Save as PDF" does: one page of A4. It prints with the rules for paper
    // only while no other media is asked for, which is why the one above is taken back, not set to the screen.
    if (browserName !== 'chromium') return
    const pdf = (await page.pdf({ preferCSSPageSize: true })).toString('latin1')
    expect(pdf.match(/\/Type\s*\/Page(?!s)\b/g)).toHaveLength(1)
    const [width, height] = /\/MediaBox\s*\[\s*0 0 ([\d.]+) ([\d.]+)\s*\]/
      .exec(pdf)!
      .slice(1)
      .map(Number)
    // 210 by 297 mm, in points of 1/72 of an inch.
    expect(Math.abs(width! - 595.3)).toBeLessThan(1)
    expect(Math.abs(height! - 841.9)).toBeLessThan(1)
  } finally {
    await startAfresh(page)
    await shopper.close()
  }
})

/** B3 */
test('a visitor who is not signed in is led to sign in, and back to the slip after it', async ({
  page,
}) => {
  await page.goto('/admin/orders/PK2612-00001/packing-slip')

  await expect(page).toHaveURL('/login?next=%2Fadmin%2Forders%2FPK2612-00001%2Fpacking-slip')
  await expect(slipOf(page)).toHaveCount(0)
})
