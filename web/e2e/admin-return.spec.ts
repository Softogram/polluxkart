import type { Page } from '@playwright/test'
import { importSample, startAfresh } from './areas'
import { becomeAdmin } from './authenticator'
import { emailsTo } from './inbox'
import {
  aCourier,
  invoicesCanBeIssued,
  onSale,
  ordered,
  todayInIndia,
  type Courier,
} from './orders'
import { ownLetters } from './shelf'
import { errorsOf, expect, problemsOf, test } from './shop'
import { postOnce } from './shopper'

// B2 asks for the refusal of a decline that another tab made first, and the browser notes its 409.
test.use({ expectedErrors: [/status of 409/] })

test.beforeAll(() => {
  test.setTimeout(120_000)
  // Changes nothing when the pincodes are in the shop already.
  importSample()
})

/** The rows B1 and B2 of docs/design/test/issue-151-returns.md. */
test('an admin records a return asked for and declines it, the shopper is told each time, and a decline from another tab is told apart', async ({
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
    await askedAndDeclined(shopper, page, sku, courier, own, look)
    await declinedInAnotherTab(shopper, page, sku, courier, own, look)
    expect(errors).toEqual([])
  } finally {
    // The areas as a new shop has them, also when the test failed.
    await startAfresh(page)
    await context.close()
  }
})

/** A new shopper's order in cash, packed, shipped and delivered by the admin's addresses. */
async function delivered(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  tracking: string,
) {
  const placed = await ordered(shopper, sku)
  const orders = `/api/v1/admin/orders/${placed.number}`
  await postOnce(admin, `${orders}/packing`, { from: 'CONFIRMED' })
  await postOnce(admin, `${orders}/shipment`, {
    from: 'PACKED',
    courierId: courier.id,
    trackingNumber: tracking,
  })
  await postOnce(admin, `${orders}/delivery`, {
    from: 'SHIPPED',
    deliveredOn: todayInIndia(),
  })
  return placed
}

const WHY = 'The seal is broken & the screen has <b>a deep scratch</b>.'

// B1: a return recorded as asked for, then declined; the page, the emails and the shopper's page say so.
async function askedAndDeclined(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { email, number } = await delivered(shopper, admin, sku, courier, `AWB ${own}/1`)
  await shopper.goto(`/account/orders/${number}`)
  const mayReturn = shopper
    .getByRole('main')
    .getByText(/^If it arrived damaged, does not work or is not what you ordered, you can ask us/)
  await expect(mayReturn).toHaveText(/you can ask us to return it until \d{1,2} \w+ \d{4}\.$/)
  const until = (await mayReturn.textContent())!.match(/until (.+)\.$/)![1]!

  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  const standing = admin.getByRole('heading', { level: 1 }).locator('..')
  const theReturn = main.getByRole('region', { name: 'The return' })
  await expect(theReturn).toContainText(`A return may be asked for until ${until}.`)
  await expect(main.getByRole('button')).toHaveText([
    'Record the cash',
    'Record a return asked for',
    /^Download invoice/,
  ])

  await main.getByRole('button', { name: 'Record a return asked for' }).click()
  const asking = admin.getByRole('alertdialog', { name: `Record a return of order ${number}?` })
  await expect(asking).toContainText(`A return may be asked for until ${until}.`)
  await expect(asking).toContainText('at no cost to them')
  // Without a reason, nothing is sent.
  await asking.getByRole('button', { name: 'Record the return' }).click()
  await expect(asking).toContainText('Please choose why the shopper asks.')
  await asking.getByRole('combobox', { name: 'Why' }).selectOption('It arrived damaged')
  await asking.getByRole('textbox', { name: 'Note for the shop' }).fill('She called on Monday.')
  await look()
  await asking.getByRole('button', { name: 'Record the return' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'return' })).toHaveText(
    'The return is recorded as asked for.',
  )
  await expect(asking).toBeHidden()
  await expect(standing).toContainText('Return requested')
  await expect(theReturn).toContainText(/Asked for on \d{1,2} \w+ \d{4}: It arrived damaged\./)
  await expect(main.getByRole('button')).toHaveText([
    'Record the cash',
    'Decline the return',
    /^Download invoice/,
  ])
  const happened = main.getByRole('region', { name: 'What happened' })
  await expect(happened).toContainText('Return requested by')
  await expect(happened).toContainText('She called on Monday.')
  await look()

  // The account's, the order's, the parcel's, the delivery's and the request's, the newest first.
  const [asked] = await emailsTo(email, 5)
  expect(asked!.Subject).toBe(`We have your request to return order ${number}`)
  expect(asked!.Text).toContain(
    `You asked us to return your order ${number}, because it arrived damaged.`,
  )
  expect(asked!.Text).toContain('You pay nothing for that.')
  expect(asked!.Text).not.toContain('She called')

  await shopper.goto(`/account/orders/${number}`)
  await expect(shopper.getByRole('main')).toContainText(
    'You asked to return it, and we are looking at your request.',
  )
  await expect(mayReturn).toHaveCount(0)

  await main.getByRole('button', { name: 'Decline the return' }).click()
  const declining = admin.getByRole('alertdialog', {
    name: `Decline the return of order ${number}?`,
  })
  await expect(declining).toContainText('The shopper reads why in an email.')
  await declining.getByRole('button', { name: 'Decline the return' }).click()
  await expect(declining).toContainText('Please write why, for the shopper.')
  await declining.getByRole('textbox', { name: 'Why, for the shopper' }).fill(WHY)
  await look()
  await declining.getByRole('button', { name: 'Decline the return' }).click()

  await expect(main.getByRole('status').filter({ hasText: 'declined' })).toHaveText(
    'The return is declined.',
  )
  await expect(declining).toBeHidden()
  await expect(standing).toContainText('Delivered')
  await expect(theReturn).toContainText(`A return may be asked for until ${until}.`)
  await expect(happened).toContainText('Return not accepted by')
  // What the admin typed, as letters.
  await expect(happened).toContainText(WHY)
  await expect(main.getByRole('button')).toHaveText([
    'Record the cash',
    'Record a return asked for',
    /^Download invoice/,
  ])
  await look()

  const [declined] = await emailsTo(email, 6)
  expect(declined!.Subject).toBe(`We could not accept the return of order ${number}`)
  expect(declined!.Text).toContain(`Why: ${WHY}`)
  expect(declined!.HTML).toContain('the screen has &lt;b&gt;a deep scratch&lt;/b&gt;')

  await shopper.goto(`/account/orders/${number}`)
  await expect(shopper.getByRole('main')).toContainText('It was delivered.')
  await expect(mayReturn).toHaveText(new RegExp(`return it until ${until}\\.$`))
  await expect(shopper.getByRole('region', { name: 'What happened' })).toContainText(
    'Return not accepted on',
  )
  expect(await problemsOf(shopper)).toEqual([])
}

// B2: another tab declined the return while this page still offered it.
async function declinedInAnotherTab(
  shopper: Page,
  admin: Page,
  sku: string,
  courier: Courier,
  own: string,
  look: () => Promise<void>,
) {
  const { number } = await delivered(shopper, admin, sku, courier, `AWB ${own}/2`)
  const orders = `/api/v1/admin/orders/${number}`
  await postOnce(admin, `${orders}/return-request`, { from: 'DELIVERED', reason: 'FAULTY' })
  await admin.goto(`/admin/orders/${number}`)
  const main = admin.getByRole('main')
  await expect(main.getByRole('region', { name: 'The return' })).toContainText(
    ': It does not work.',
  )
  await expect(main.getByRole('button', { name: 'Decline the return' })).toBeVisible()
  await postOnce(admin, `${orders}/return-decline`, {
    from: 'RETURN_REQUESTED',
    note: 'Declined in the other tab.',
  })

  await main.getByRole('button', { name: 'Decline the return' }).click()
  const declining = admin.getByRole('alertdialog', {
    name: `Decline the return of order ${number}?`,
  })
  await declining.getByRole('textbox', { name: 'Why, for the shopper' }).fill('Opened and used.')
  await declining.getByRole('button', { name: 'Decline the return' }).click()

  await expect(main.getByRole('alert')).toContainText(
    'Somebody changed this order since you looked.',
  )
  await expect(declining).toBeHidden()
  // The page loaded the order again: delivered, as the other tab left it, with one decline in its history.
  await expect(admin.getByRole('heading', { level: 1 }).locator('..')).toContainText('Delivered')
  await expect(main.getByRole('button', { name: 'Decline the return' })).toHaveCount(0)
  const happened = main.getByRole('region', { name: 'What happened' })
  await expect(happened).toContainText('Declined in the other tab.')
  await expect(happened).not.toContainText('Opened and used.')
  await expect(happened.getByText(/^Return not accepted$/)).toHaveCount(1)
  await look()
}
