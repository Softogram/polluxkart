import { becomeAdmin } from './authenticator'
import { goByKeyboard } from './keyboard'
import { add, ownLetters, sell } from './shelf'
import { expect, test } from './shop'

// The shop refuses to take away more than there is.
test.use({ expectedErrors: [/status of 409/] })

test('an admin receives units of a version, takes damaged ones away, and sees both in the history', async ({
  page,
  look,
  browserName,
  isMobile,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = ownLetters()
  const email = await becomeAdmin(page)
  const category = await add(page, 'categories', { name: `Phones ${own}` })
  const colour = await add(page, `categories/${category}/fields`, {
    ...{ kind: 'CHOICE', label: 'Colour', group: 'Body', unit: null, choices: ['Black'] },
    ...{ filterable: true, comparable: true, variant: true },
  })
  await sell(page, {
    name: `Galaxy ${own}`,
    modelNumber: `G-${own}`,
    category: { id: category },
    brand: `Samsung ${own}`,
    pricePaise: 999_900,
    versions: [{ options: { [colour]: 'Black' } }],
  })
  const title = page.getByRole('heading', { level: 1 })
  const numbers = page.getByRole('definition')
  const status = (part: string) => page.getByRole('region', { name: part }).getByRole('status')

  await page.goto('/admin/products')
  await page.getByRole('link', { name: `Galaxy ${own}` }).click()
  await page.getByRole('link', { name: 'Stock of Black' }).click()
  await expect(title).toHaveText(`Stock of Galaxy ${own}, Black`)
  await expect(page.getByText(/^Code [0-9A-F-]+$/)).toBeVisible()
  await expect(numbers).toHaveText(['0', '0', '0'])
  await expect(page.getByText('Out of stock', { exact: true })).toBeVisible()
  await expect(page.getByText('Nothing yet. The first receipt starts the history.')).toBeVisible()
  await look()

  // What happened, before any form.
  await expect(page.getByLabel('How many arrived')).toHaveCount(0)
  await page.getByRole('button', { name: /^New units arrived/ }).click()
  await expect(page.getByRole('button', { name: /^New units arrived/ })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
  await page.getByLabel('How many arrived').fill('10')
  await page.getByLabel('Note (optional)').fill('Bill 42 from Acme')
  await expect(page.getByText('0 in the shop become 10.')).toBeVisible()
  await look()
  await page.getByRole('button', { name: 'Add 10 units' }).click()
  await expect(status('New units arrived')).toHaveText('10 units received. 10 in the shop now.')
  await expect(numbers).toHaveText(['10', '0', '10'])

  // By keyboard, as somebody at a counter does it.
  await page.getByRole('button', { name: /^The number is wrong/ }).click()
  const gone = page.getByLabel('How many are gone')
  await goByKeyboard(gone, browserName)
  await page.keyboard.type('2')
  await page.getByLabel('Why').selectOption('Damaged')
  await page.getByRole('button', { name: 'Take them away' }).click()
  const question = page.getByRole('alertdialog', { name: 'Take 2 units away?' })
  await expect(question).toContainText(`2 units of Galaxy ${own} (Black, code`)
  await expect(question).toContainText('leave the stock as damaged. 10 in the shop become 8.')
  await look()
  await question.getByRole('button', { name: 'Take them away' }).press('Enter')
  await expect(status('The number is wrong')).toHaveText('2 units taken away. 8 in the shop now.')
  await expect(numbers).toHaveText(['8', '0', '8'])

  // More than there are: refused, and nothing changes.
  await gone.fill('9')
  await page.getByLabel('Why').selectOption('Lost')
  await page.getByRole('button', { name: 'Take them away' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Take them away' }).click()
  await expect(
    page.getByRole('region', { name: 'The number is wrong' }).getByRole('alert'),
  ).toHaveText(
    'There are not that many units in the shop that are free. Units held for orders cannot be taken away.',
  )
  await expect(numbers).toHaveText(['8', '0', '8'])

  const rows = page.getByRole('row')
  await expect(rows).toHaveCount(3)
  await expect(rows.nth(1)).toContainText('Adjusted: damaged')
  await expect(rows.nth(1)).toContainText(email)
  await expect(rows.nth(1)).toContainText('\u22122')
  await expect(rows.nth(2)).toContainText('Received')
  await expect(rows.nth(2)).toContainText('Bill 42 from Acme')
  await expect(rows.nth(2)).toContainText('+10')
  // The time, as people in India read it.
  await expect(rows.nth(2)).toContainText(/\d{1,2} \w+ \d{4} at \d{1,2}:\d{2} [ap]m/)
  await look()

  await page
    .getByRole('navigation', { name: 'Where you are' })
    .getByRole('link', { name: `Galaxy ${own}` })
    .click()
  await expect(title).toHaveText(`Galaxy ${own}`)
  if (isMobile) {
    await expect(page.getByText('8 in the shop, 8 can be sold.')).toBeVisible()
  } else {
    // In the shop, then what can be sold, in the row of the version.
    const cells = page.getByRole('row').filter({ hasText: 'Black' }).getByRole('cell')
    await expect(cells.nth(3)).toHaveText('8')
    await expect(cells.nth(4)).toHaveText(/^(Low)?8$/)
  }
})
