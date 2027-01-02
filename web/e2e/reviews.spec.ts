import type { Locator, Page } from '@playwright/test'
import { listed, openArea } from './admin-frame'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { aCourier, invoicesCanBeIssued, onSale, ordered, todayInIndia } from './orders'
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

/**
 * Rows R1 and R2 of docs/design/test/issue-161-review-moderation.md: a review of one star is published like any other,
 * taken down with a reason that its shopper reads, and nobody but an admin reaches the queue.
 */
test('an admin publishes a review of one star, takes it down with a reason, and its shopper reads why', async ({
  page,
  look,
  browser,
}) => {
  test.slow()
  const adminContext = await browser.newContext()
  const admin = await adminContext.newPage()
  const strangerContext = await browser.newContext()
  const stranger = await strangerContext.newPage()
  const errors = [...[admin, stranger].map(errorsOf)]
  // An account made without the pages has no name, so the shop names it by its email address.
  const adminName = await becomeAdmin(admin)
  try {
    await invoicesCanBeIssued(admin)
    const own = ownLetters()
    const sku = await onSale(admin, own)
    const courier = await aCourier(admin, `Swift ${own}`)
    const product = `/p/zorvex-${own}-charger-${own}`
    const { number } = await ordered(page, sku)
    await delivered(admin, number, courier.id, `AWB ${own}`)

    // The shopper writes one star, with something that looks like a script.
    const title = `<script>window.ran = "title"</script> Stopped charging ${own}`
    const part = page.getByRole('region', { name: 'Reviews' })
    await expect(async () => {
      await page.goto(product)
      await expect(part.getByRole('button', { name: 'Write a review' })).toBeVisible({
        timeout: 2_000,
      })
    }).toPass({ timeout: 30_000 })
    await part.getByRole('button', { name: 'Write a review' }).click()
    await expect(part).toContainText(
      'Every review is read before it is published, good or bad. A review is not published only when it has abusive words, personal details, advertising or a link, or when it is not about this product.',
    )
    await part.getByRole('radio', { name: '1 star' }).check()
    await part.getByRole('textbox', { name: 'Title' }).fill(title)
    await part
      .getByRole('textbox', { name: 'Your review' })
      .fill('It stopped charging after a week.\nCall me on 98765 43210.')
    await part.getByRole('textbox', { name: 'Shown as' }).fill('Asha')
    await part.getByRole('button', { name: 'Send the review' }).click()
    await expect(part.getByText(/^Waiting to be checked\./)).toBeVisible()
    // Its brand's page is kept for everybody, so this visit is what the next ones get until a review is published.
    await noStarsInLists(stranger, own)

    const id = await published(admin, title, adminName)
    await expect(async () => {
      await stranger.goto(product)
      const seen = stranger.getByRole('region', { name: 'Reviews' })
      await expect(seen.getByRole('heading', { name: title })).toBeVisible({ timeout: 2_000 })
      await expect(seen).toContainText('1.0 out of 5, from 1 review')
      await expect(seen.getByText('1 star out of 5')).toBeVisible()
    }).toPass({ timeout: 30_000 })
    expect(await stranger.evaluate(() => (window as { ran?: string }).ran)).toBeUndefined()
    await oneStarInLists(stranger, own)

    await takenDown(admin, adminName)
    await expect(async () => {
      await stranger.goto(product)
      const seen = stranger.getByRole('region', { name: 'Reviews' })
      await expect(seen).toContainText('No reviews yet.', { timeout: 2_000 })
      await expect(seen.getByText(title)).toHaveCount(0)
    }).toPass({ timeout: 30_000 })
    await noStarsInLists(stranger, own)
    await page.goto(product)
    await expect(part).toContainText(
      'Not published. The shop did not publish it, because it has personal details, such as a phone number, an email or an address. If you change it, it is checked again.',
    )
    await look()

    // The history names the admin and says what each step changed.
    await admin.goto(`/admin/audit?subject=${id}`)
    const history = admin.getByRole('main')
    await expect(history).toContainText('Review published')
    await expect(history).toContainText('Review taken down')
    await expect(history).toContainText(
      'Personal details, such as a phone number, an email or an address',
    )

    expect(errors.flat()).toEqual([])

    // R2: a shopper learns nothing at either address of admins. The queue streams its loading boxes with status 200
    // before the API's refusal turns it into "not found"; the page of one review has none, so it is 404. The tab is
    // its own, and its only line in the console may be the browser's own for that 404: nothing that the page asked
    // from the browser was refused.
    const shopperTab = await page.context().newPage()
    const shopperSaid = errorsOf(shopperTab)
    for (const [address, status] of [
      ['/admin/reviews', 200],
      [`/admin/reviews/${id}`, 404],
    ] as const) {
      const answer = await shopperTab.goto(address)
      expect(answer!.status()).toBe(status)
      await expect(shopperTab.getByRole('main')).toContainText('We could not find this page')
      await expect(shopperTab.locator('body')).not.toContainText('Stopped charging')
    }
    expect(shopperSaid.filter((line) => !/status of 404/.test(line))).toEqual([])
    await shopperTab.close()
    // A stranger is asked to sign in first, as at every address of admins, and would come back there.
    const strangerTab = await strangerContext.newPage()
    const strangerSaid = errorsOf(strangerTab)
    for (const address of ['/admin/reviews', `/admin/reviews/${id}`]) {
      await strangerTab.goto(address)
      await expect(strangerTab).toHaveURL(`/login?next=${encodeURIComponent(address)}`)
      await expect(strangerTab.locator('body')).not.toContainText('Stopped charging')
    }
    expect(strangerSaid).toEqual([])
    await strangerTab.close()
  } finally {
    await startAfresh(admin)
    await adminContext.close()
    await strangerContext.close()
  }
})

/**
 * Row B1 of docs/design/test/issue-396-stars-on-cards.md. Of the lists that show the product: the page of its brand,
 * which is kept for everybody, and a search, which is not.
 */
const listsWith = (own: string) => [`/brands/zorvex-${own}`, `/search?q=zorvex+${own}`]

const cardOf = (stranger: Page, own: string) =>
  stranger.getByRole('article').filter({ hasText: `Charger ${own}` })

async function noStarsInLists(stranger: Page, own: string) {
  for (const list of listsWith(own)) {
    await expect(async () => {
      await stranger.goto(list)
      await expect(cardOf(stranger, own)).toHaveCount(1, { timeout: 2_000 })
      await expect(cardOf(stranger, own)).not.toContainText(/out of 5|review/, { timeout: 2_000 })
    }).toPass({ timeout: 30_000 })
    await expect(cardOf(stranger, own).locator('svg.lucide-star')).toHaveCount(0)
  }
}

async function oneStarInLists(stranger: Page, own: string) {
  for (const list of listsWith(own)) {
    await expect(async () => {
      await stranger.goto(list)
      await expect(cardOf(stranger, own)).toContainText('1.0 out of 5, from 1 review', {
        timeout: 2_000,
      })
    }).toPass({ timeout: 30_000 })
    await expect(cardOf(stranger, own).getByText('1.0 (1)', { exact: true })).toBeVisible()
    expect(await problemsOf(stranger)).toEqual([])
  }
}

/** The admin finds the review in the queue, opens it and publishes it. Its id, from the page's address. */
async function published(admin: Page, title: string, adminName: string) {
  await admin.goto('/admin')
  await expect(
    admin.getByRole('main').getByRole('link', { name: /reviews? to check$/ }),
  ).toHaveAttribute('href', '/admin/reviews')
  await openArea(admin, 'Reviews')
  await expect(admin).toHaveURL(/\/admin\/reviews$/)
  const main = admin.getByRole('main')
  // The queue shows the review that waited longest, and the decision right below it (look B of #428).
  await expect(main.getByRole('region', { name: 'Are the words all right?' })).toBeVisible()
  expect(await problemsOf(admin)).toEqual([])
  // Earlier runs may have left reviews that wait, so the list of every review finds this one, the newest first.
  // Exact, because more than six that wait add the link "See every review that waits".
  await main.getByRole('link', { name: 'Every review', exact: true }).click()
  await expect(admin).toHaveURL(/\/admin\/reviews\/every$/)
  await main.getByLabel('Status', { exact: true }).selectOption('PENDING')
  await main.getByLabel('Order', { exact: true }).selectOption('NEWEST')
  await main.getByRole('button', { name: 'Search' }).click()
  // The form sends each field, as the other lists of admins do.
  await expect(admin).toHaveURL(/\/admin\/reviews\/every\?status=PENDING&sort=NEWEST$/)
  // A row of the table on a laptop, a card on a phone.
  const row = listed(main, 'Reviews').filter({ hasText: title })
  await expect(row).toContainText('Waiting to be checked')
  await expect(row).toContainText('1 star out of 5')
  expect(await problemsOf(admin)).toEqual([])
  await row.getByRole('link', { name: `Open ${title}` }).click()

  await expect(admin.getByRole('heading', { level: 1 })).toHaveText(/^Review of Zorvex/)
  await expect(admin.getByRole('article')).toContainText('Call me on 98765 43210.')
  expect(await admin.evaluate(() => (window as { ran?: string }).ran)).toBeUndefined()
  expect(await problemsOf(admin)).toEqual([])
  // Exactly, because a name is matched in part, and "Do not publish" holds it too.
  await admin.getByRole('button', { name: 'Publish', exact: true }).click()
  await expect(admin.getByRole('status').filter({ hasText: 'Published.' })).toHaveText(
    "Published. It stands on the product's page now.",
  )
  await expect(admin.getByRole('button', { name: 'Take down' })).toBeVisible()
  await expect(admin.getByRole('main')).toContainText(`Published by ${adminName},`)
  return admin.url().split('/').at(-1)!
}

/** The admin takes the review down, because of the phone number in it. */
async function takenDown(admin: Page, adminName: string) {
  await admin.getByRole('button', { name: 'Take down' }).click()
  const asking = admin.getByRole('alertdialog', { name: 'Take this review down?' })
  await expect(asking).toContainText(
    'Few stars, a complaint, or a bad word about the shop, the delivery or the price are not a reason. Publish those.',
  )
  // Nothing is sent without a reason.
  await asking.getByRole('button', { name: 'Take it down' }).click()
  await expect(asking).toContainText('Please choose why.')
  await asking.getByLabel('Why').selectOption('PERSONAL_DETAILS')
  expect(await problemsOf(admin)).toEqual([])
  await asking.getByRole('button', { name: 'Take it down' }).click()
  await expect(asking).toHaveCount(0)
  await expect(admin.getByRole('status').filter({ hasText: 'Taken down' })).toHaveText(
    "Taken down. It left the product's page.",
  )
  await expect(admin.getByRole('main')).toContainText(`Not published by ${adminName}, `)
  await expect(admin.getByRole('main')).toContainText(
    'because it has personal details, such as a phone number, an email or an address.',
  )
}

/** Packed, shipped and delivered by the admin's addresses. */
async function delivered(admin: Page, number: string, courierId: string, tracking: string) {
  const orders = `/api/v1/admin/orders/${number}`
  await postOnce(admin, `${orders}/packing`, { from: 'CONFIRMED' })
  await postOnce(admin, `${orders}/shipment`, {
    from: 'PACKED',
    courierId,
    trackingNumber: tracking,
  })
  await postOnce(admin, `${orders}/delivery`, {
    from: 'SHIPPED',
    deliveredOn: todayInIndia(),
  })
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
