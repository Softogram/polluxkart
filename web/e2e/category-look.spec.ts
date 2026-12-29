import { randomUUID } from 'node:crypto'
import type { Page } from '@playwright/test'
import { becomeAdmin } from './authenticator'
import { painted } from './painter'
import { expect, test } from './shop'
import { post } from './shopper'

// E1 and E2 of docs/design/test/issue-436-category-picture.md.

interface Look {
  icon: string | null
  picture: { id: string; files: { address: string }[] } | null
}

/** What the API keeps, which is what the tiles of the front page will show (#437). */
async function lookOf(page: Page, category: string): Promise<Look> {
  const answer = await page.request.get(`/api/v1/admin/catalog/categories/${category}`)
  expect(answer.status()).toBe(200)
  return ((await answer.json()) as { look: Look }).look
}

test('an admin gives a category an icon and a picture, and takes the picture away', async ({
  page,
  look,
}) => {
  // The command that makes somebody an admin starts a second copy of the API.
  test.slow()
  const own = randomUUID().slice(0, 8)
  await becomeAdmin(page)
  const add = async (data: object) => {
    const answer = await post(page, '/api/v1/admin/catalog/categories', data)
    return ((await answer.json()) as { id: string }).id
  }
  const phones = await add({ name: `Phones ${own}` })
  const covers = await add({ name: `Covers ${own}`, parent: phones })

  await page.goto(`/admin/categories/${phones}`)
  const part = page.getByRole('region', { name: 'On the front page' })
  const icons = part.getByRole('group', { name: 'Icon' })
  await expect(icons.getByRole('radio', { name: 'None, a parcel' })).toBeChecked()
  await look()

  await icons.getByRole('radio', { name: 'Phones', exact: true }).check()
  const save = part.getByRole('button', { name: 'Save' })
  const news = part.getByRole('status')
  // The page is built again after a save, and its button is busy until then. A reload before that breaks it off,
  // and WebKit writes "Load failed": GitHub's run of #437 reloaded 100 milliseconds after "Saved." on the iPhone.
  const saved = async () => {
    await expect(news).toHaveText('Saved.')
    await expect(save).not.toHaveAttribute('aria-busy')
  }
  await save.click()
  await saved()
  await expect.poll(() => lookOf(page, phones)).toEqual({ icon: 'PHONE', picture: null })

  await part.getByLabel('Upload a picture').setInputFiles({
    name: 'phones.png',
    mimeType: 'image/png',
    buffer: await painted(page, 'image/png', 1600, 1200),
  })
  await expect(news).toHaveText('Uploaded. Press "Save" to show it.')
  const picture = part.getByRole('img', { name: `The picture of Phones ${own}` })
  await expect(picture).toBeVisible()
  // It has arrived, and in its shape.
  await expect
    .poll(() =>
      picture.evaluate(({ naturalWidth, naturalHeight }: HTMLImageElement) =>
        (naturalWidth / naturalHeight).toFixed(2),
      ),
    )
    .toBe('1.33')
  await look()
  await save.click()
  await saved()
  await expect.poll(async () => (await lookOf(page, phones)).picture?.files.length).toBe(3)
  await page.reload()
  await expect(part.getByLabel('Change the picture')).toBeVisible()
  await expect(picture).toBeVisible()

  await part.getByRole('button', { name: 'Remove the picture' }).click()
  await expect(picture).toBeHidden()
  await save.click()
  await saved()
  await expect.poll(() => lookOf(page, phones)).toEqual({ icon: 'PHONE', picture: null })
  await page.reload()
  await expect(icons.getByRole('radio', { name: 'Phones', exact: true })).toBeChecked()
  await expect(part.getByLabel('Upload a picture')).toBeVisible()
  await look()

  await page.goto(`/admin/categories/${covers}`)
  await expect(
    page.getByText('Only a category at the top has a picture and an icon.'),
  ).toBeVisible()
  await expect(page.getByRole('group', { name: 'Icon' })).toHaveCount(0)
  await look()
})
