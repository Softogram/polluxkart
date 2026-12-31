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

  // A draft opens at its last step, which says what it still needs.
  await page.goto(`/admin/products/${product}`)
  await expect(page.getByText('Still needed: a picture.')).toBeVisible()
  await page.getByRole('link', { name: 'Change pictures' }).click()
  await expect(page.getByText('Step 3 of 5: Pictures')).toBeAttached()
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
  await page.getByRole('button', { name: 'Earlier picture 2' }).click()
  await page.getByRole('button', { name: 'Save, and go on to the specifications' }).click()
  await expect(page.getByText('Step 4 of 5: Specifications')).toBeAttached()

  // Back at the step of the pictures, as the API keeps them: in their new order, the first one the main one.
  await page.goto(`/admin/products/${product}/pictures`)
  const texts = page.getByLabel('What is to be seen on it')
  await expect(texts).toHaveCount(2)
  await expect(texts.first()).toHaveValue('Pocket 5 from the back')
  await expect(page.getByText('Main picture')).toHaveCount(1)
  const pictures = page.getByRole('list', { name: 'Pictures' }).locator('img')
  await expect(pictures).toHaveCount(2)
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

  await page.goto(`/admin/products/${product}`)
  const parts = page.getByRole('region', { name: 'Is everything there?' })
  await expect(parts.getByText('2 pictures', { exact: true })).toBeVisible()
  await expect(page.getByText('Still needed: a picture.')).toHaveCount(0)
})
