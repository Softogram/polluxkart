import { randomUUID } from 'node:crypto'
import { becomeAdmin } from './authenticator'
import { painted } from './painter'
import { expect, test } from './shop'
import { post } from './shopper'

test('an admin gives a product its pictures', async ({ page, look }) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = randomUUID().slice(0, 8)
  await becomeAdmin(page)
  const add = async (what: string, data: object) => {
    const answer = await post(page, `/api/v1/admin/catalog/${what}`, data)
    return ((await answer.json()) as { id: string }).id
  }
  const category = await add('categories', { name: `Phones ${own}` })
  const brand = await add('brands', { name: `Acme ${own}` })
  const product = await add('products', { name: 'Pocket 5', category, brand })

  await page.goto(`/admin/products/${product}`)
  await expect(page.getByText('a picture', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: 'Change the pictures' }).click()
  await look()

  // A web page that says it is a picture, a picture that is too small, and a good one of each kind.
  await page.getByLabel('Add pictures').setInputFiles([
    { name: 'page.png', mimeType: 'image/png', buffer: Buffer.from('<script>alert(1)</script>') },
    {
      name: 'small.png',
      mimeType: 'image/png',
      buffer: await painted(page, 'image/png', 300, 300),
    },
    {
      name: 'front.png',
      mimeType: 'image/png',
      buffer: await painted(page, 'image/png', 2400, 1800),
    },
    {
      name: 'back.jpg',
      mimeType: 'image/jpeg',
      buffer: await painted(page, 'image/jpeg', 700, 1400),
    },
  ])
  await expect(page.getByText('page.png: This is no picture')).toBeVisible()
  await expect(page.getByText('small.png: It is too small')).toBeVisible()
  await expect(
    page.getByRole('listitem').filter({ has: page.getByLabel('What is to be seen') }),
  ).toHaveCount(2)
  await page.getByLabel('What is to be seen').nth(1).fill('Pocket 5 from the back')
  await look()
  await page.getByRole('button', { name: 'Move up picture 2' }).click()
  await page.getByRole('button', { name: 'Save' }).click()

  const pictures = page.getByRole('region', { name: 'Pictures' }).getByRole('img')
  await expect(pictures).toHaveCount(2)
  await expect(pictures.first()).toHaveAccessibleName('Pocket 5 from the back')
  await pictures.last().scrollIntoViewIfNeeded()
  // They have arrived, and in the right shape.
  await expect
    .poll(() =>
      pictures.evaluateAll((all) =>
        (all as HTMLImageElement[]).map(({ naturalWidth, naturalHeight }) =>
          (naturalWidth / naturalHeight).toFixed(2),
        ),
      ),
    )
    .toEqual(['0.50', '1.33'])
  await look()
  await expect(page.getByText('a picture', { exact: true })).toBeHidden()
})
