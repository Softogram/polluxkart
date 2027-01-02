import { listed } from './admin-frame'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import { aCourier, invoicesCanBeIssued, onSale, ordered } from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The row B1 of docs/design/test/issue-453-correct-tracking-number.md. */
test('an admin corrects a mistyped tracking number, the page and the shopper get the right link, and the history keeps both', async ({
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
    await invoicesCanBeIssued(page)
    const own = ownLetters()
    const sku = await onSale(page, own)
    const courier = await aCourier(page, `Swift ${own}`)
    // A number without spaces, as long as a number may be: it must break on a phone, not push the page wider.
    const wrong = `WRONG${own}`.padEnd(40, '7')
    const right = `AWB ${own}/2`
    const { email, number } = await ordered(shopper, sku)
    await postOnce(page, `/api/v1/admin/orders/${number}/packing`, { from: 'CONFIRMED' })
    await postOnce(page, `/api/v1/admin/orders/${number}/shipment`, {
      from: 'PACKED',
      courierId: courier.id,
      trackingNumber: wrong,
    })

    await page.goto(`/admin/orders/${number}`)
    const main = page.getByRole('main')
    const parcel = main.getByRole('region', { name: 'The parcel' })
    await expect(parcel).toContainText(`On its way with ${courier.name}, tracking number ${wrong}.`)
    // Look B (#424): the next step, the other steps and the papers keep their places; the correction is the parcel's.
    await expect(main.getByRole('button')).toHaveText([
      'Mark as delivered',
      'Record as come back',
      /^Download invoice/,
      'Correct the tracking number',
    ])
    expect(await parcel.evaluate((box) => box.scrollWidth - box.clientWidth)).toBe(0)
    await look()

    await parcel.getByRole('button', { name: 'Correct the tracking number' }).click()
    const correcting = page.getByRole('alertdialog', {
      name: `Correct the tracking number of order ${number}?`,
    })
    await expect(correcting).toContainText(
      `It left with ${courier.name}, tracking number ${wrong}.`,
    )
    await correcting.getByRole('button', { name: 'Correct the number' }).click()
    await expect(correcting).toContainText('Please type the right tracking number.')
    await correcting.getByLabel(/Right tracking number/).fill(`  ${right}  `)
    await look()
    await correcting.getByRole('button', { name: 'Correct the number' }).click()

    await expect(main.getByRole('status').filter({ hasText: 'corrected' })).toHaveText(
      'The tracking number is corrected. The shopper gets an email with the right number and link.',
    )
    await expect(correcting).toBeHidden()
    await expect(parcel).toContainText(`On its way with ${courier.name}, tracking number ${right}.`)
    const link = `https://courier.example/track/${encodeURIComponent(right)}`
    await expect(
      parcel.getByRole('link', { name: 'Follow the parcel (opens in a new tab)' }),
    ).toHaveAttribute('href', link)
    await expect(main.getByRole('region', { name: 'What happened' })).toContainText(
      `From ${wrong} to ${right}.`,
    )
    await look()

    // The account's, the order's, the parcel's and the right number's, the newest first.
    const [corrected] = await emailsTo(email, 4)
    expect(corrected!.Subject).toBe(`The right tracking number of your order ${number}`)
    expect(corrected!.Text).toContain(right)
    expect(corrected!.Text).toContain(link)
    expect(corrected!.Text).not.toContain(wrong)
    expect(corrected!.HTML).not.toContain(wrong)
    // Two links: the courier's page and the order's page.
    expect(corrected!.Text).toContain(`/account/orders/${number}`)

    await shopper.goto(`/account/orders/${number}`)
    const shoppersParcel = shopper.getByRole('region', { name: 'The parcel' })
    await expect(shoppersParcel).toContainText(`tracking number ${right}.`)
    await expect(shoppersParcel.getByRole('link')).toHaveAttribute('href', link)
    await expect(shopper.getByRole('button', { name: 'Correct the tracking number' })).toHaveCount(
      0,
    )
    expect(await problemsOf(shopper)).toEqual([])

    // The history of changes keeps both numbers, with the admin and the moment.
    await page.goto(`/admin/audit?subject=${encodeURIComponent(number)}`)
    const entries = listed(page.getByRole('main'), /^Changes of /).filter({
      hasText: 'Tracking number of an order corrected',
    })
    // An entry is written a moment after its change.
    await expect(async () => {
      await page.reload()
      await expect(entries).toHaveCount(1, { timeout: 1000 })
    }).toPass()
    await expect(entries.first().getByRole('definition')).toHaveText(`from ${wrong} to ${right}`)
    await look()
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})
