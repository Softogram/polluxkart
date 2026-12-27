import type { Locator, Page } from '@playwright/test'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { aCourier, invoicesCanBeIssued, onSale, ordered } from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** Row B1 of docs/design/test/issue-160-verified-reviews.md. */
test('a shopper who received a product reviews it, changes and deletes the review, and nobody else sees it before an admin', async ({
  page,
  look,
  browser,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const adminContext = await browser.newContext()
  const admin = await adminContext.newPage()
  const strangerContext = await browser.newContext()
  const stranger = await strangerContext.newPage()
  const errors = [...[admin, stranger].map(errorsOf)]
  await becomeAdmin(admin)
  try {
    await invoicesCanBeIssued(admin)
    const own = ownLetters()
    const sku = await onSale(admin, own)
    const courier = await aCourier(admin, `Swift ${own}`)
    const product = `/p/zorvex-${own}-charger-${own}`
    const { number } = await ordered(page, sku)

    // Ordered, and not yet received.
    await page.goto(product)
    const part = page.getByRole('region', { name: 'Reviews' })
    await expect(part).toContainText('No reviews yet.')
    await expect(part).toContainText('Only shoppers who received this product can review it.')
    await expect(part.getByRole('button', { name: 'Write a review' })).toHaveCount(0)

    await delivered(admin, number, courier.id, `AWB ${own}`)
    // The shop's own account reads that it writes none, and its browser hears no refusal.
    await admin.goto(product)
    await expect(admin.getByRole('region', { name: 'Reviews' })).toContainText(
      "Only shoppers write reviews. The shop's own accounts write none.",
    )
    expect(await problemsOf(admin)).toEqual([])
    await written(page, part, product, look)
    await strangerSeesNothing(stranger, product)
    await changed(part, look)
    await deleted(page, part, look)
    await strangerSeesNothing(stranger, product)
    expect(errors.flat()).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(admin)
    await adminContext.close()
    await strangerContext.close()
  }
})

/** Packed, shipped and delivered by the admin's addresses. */
async function delivered(admin: Page, number: string, courierId: string, tracking: string) {
  const orders = `/api/v1/admin/orders/${number}`
  await postOnce(admin, `${orders}/packing`, { from: 'CONFIRMED' })
  await postOnce(admin, `${orders}/shipment`, {
    from: 'PACKED',
    courierId,
    trackingNumber: tracking,
  })
  await postOnce(admin, `${orders}/delivery`, { from: 'SHIPPED' })
}

/** What a shopper typed that looks like HTML. The page shows it as letters, and none of it runs. */
const TITLE = '<script>window.ran = "title"</script> Charges fast'
const TEXT = '<img src=x onerror="window.ran = \'text\'">\nCharges my phone in an hour.'

async function written(page: Page, part: Locator, product: string, look: () => Promise<void>) {
  // Review hears of the delivery a moment after the admin marked it.
  await expect(async () => {
    await page.goto(product)
    await expect(part.getByRole('button', { name: 'Write a review' })).toBeVisible({
      timeout: 2_000,
    })
  }).toPass({ timeout: 30_000 })
  await part.getByRole('button', { name: 'Write a review' }).click()
  await expect(part.getByRole('radio')).toHaveCount(5)
  // An account made without the pages has no name, so nothing stands there to begin with.
  await expect(part.getByRole('textbox', { name: 'Shown as' })).toHaveValue('')
  await look()

  // Without stars, nothing is sent.
  await part.getByRole('textbox', { name: 'Title' }).fill(TITLE)
  await part.getByRole('textbox', { name: 'Your review' }).fill(TEXT)
  await part.getByRole('button', { name: 'Send the review' }).click()
  await expect(part.getByRole('group', { name: 'Your rating' })).toContainText(
    'Please fill this in.',
  )
  await expect(part.getByRole('radio', { name: '1 star' })).toBeFocused()

  await part.getByRole('radio', { name: '4 stars' }).check()
  await part.getByRole('textbox', { name: 'Shown as' }).fill('Priya')
  await part.getByRole('button', { name: 'Send the review' }).click()

  await expect(part.getByText(/^Waiting to be checked\./)).toBeVisible()
  await expect(part.getByText(TITLE)).toBeVisible()
  await expect(part.getByText(/Charges my phone in an hour/)).toHaveText(TEXT)
  await expect(part.getByRole('heading', { name: 'Your review' })).toBeFocused()
  expect(await page.evaluate(() => (window as { ran?: string }).ran)).toBeUndefined()
  // Waiting, so the part for everybody says the same as before.
  await expect(part).toContainText('No reviews yet.')
  await look()

  // Kept by the API, not by this tab.
  await page.reload()
  await expect(part.getByText(TITLE)).toBeVisible()
  expect(await page.evaluate(() => (window as { ran?: string }).ran)).toBeUndefined()
}

async function changed(part: Locator, look: () => Promise<void>) {
  await part.getByRole('button', { name: 'Change' }).click()
  await expect(part.getByRole('radio', { name: '4 stars' })).toBeChecked()
  await expect(part.getByRole('textbox', { name: 'Title' })).toHaveValue(TITLE)
  await part.getByRole('radio', { name: '2 stars' }).check()
  await part.getByRole('textbox', { name: 'Title' }).fill('Charges slowly after a week')
  await look()
  await part.getByRole('button', { name: 'Save the change' }).click()

  await expect(part.getByText('Charges slowly after a week')).toBeVisible()
  await expect(part.getByText('2 stars out of 5')).toBeVisible()
  await expect(part.getByText(/^Waiting to be checked\./)).toBeVisible()
}

async function deleted(page: Page, part: Locator, look: () => Promise<void>) {
  await part.getByRole('button', { name: 'Delete' }).click()
  const asking = page.getByRole('alertdialog', { name: 'Delete your review?' })
  await expect(asking).toContainText('Nobody has read it yet.')
  await look()
  await asking.getByRole('button', { name: 'Delete the review' }).click()

  await expect(part.getByRole('button', { name: 'Write a review' })).toBeVisible()
  await expect(part.getByRole('status')).toHaveText('Your review is deleted.')
  await expect(part.getByText('Charges slowly after a week')).toHaveCount(0)
}

/** Somebody who is not signed in reads no review that waits, and is asked to sign in. */
async function strangerSeesNothing(stranger: Page, product: string) {
  await stranger.goto(product)
  const part = stranger.getByRole('region', { name: 'Reviews' })
  await expect(part).toContainText('No reviews yet.')
  await expect(part).toContainText('Bought this here? Sign in to write a review.')
  await expect(part.getByRole('link', { name: 'Sign in to write a review' })).toHaveAttribute(
    'href',
    `/login?next=${encodeURIComponent(product)}`,
  )
  await expect(part.getByText(/Charges/)).toHaveCount(0)
  expect(await problemsOf(stranger)).toEqual([])
}
