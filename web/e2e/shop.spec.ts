import { expect, test } from '@playwright/test'
import { errorsOf, problemsOf } from './shop'

/** That the tests of all other files would notice. Each mistake is put into a page that has none. */
test.beforeEach(async ({ page }) => {
  await page.goto('/about')
  expect(await problemsOf(page)).toEqual([])
})

for (const [what, html, problem] of [
  ['a picture without a text', '<img src="/icon.svg">', /^image-alt: /],
  ['text that is too faint', '<p style="color: #999">Free delivery</p>', /^color-contrast: /],
  [
    'a button that is too small for a thumb',
    '<button style="width: 30px; height: 44px">+</button>',
    /^"\+" is 30 by 44px/,
  ],
  [
    'a box to tick whose label is too small for a thumb',
    '<label style="display: block; width: 200px; height: 30px"><input type="checkbox"> Gift</label>',
    /^"Gift" is 200 by 30px/,
  ],
  ['a page that is too wide', '<p style="width: 200vw">Wide</p>', /px too wide$/],
] as const) {
  test(`${what} is noticed`, async ({ page }) => {
    await page.locator('main').evaluate((main, added) => {
      main.insertAdjacentHTML('beforeend', added)
    }, html)

    expect(await problemsOf(page)).toEqual([expect.stringMatching(problem)])
  })
}

test('a small box to tick is fine when its label is large enough', async ({ page }) => {
  await page.locator('main').evaluate((main) => {
    main.insertAdjacentHTML(
      'beforeend',
      '<label style="display: block; width: 200px; height: 44px"><input type="checkbox"> Gift</label>',
    )
  })

  expect(await problemsOf(page)).toEqual([])
})

test('a colour pair that the owner still has to decide about is let through', async ({ page }) => {
  await page.locator('main').evaluate((main) => {
    main.insertAdjacentHTML('beforeend', '<p class="bg-primary text-primary-foreground">Buy</p>')
  })

  expect(await problemsOf(page)).toEqual([])
})

test('a script that our policy stopped is noticed', async ({ page }) => {
  const errors = errorsOf(page)

  await page.evaluate(() => {
    const script = document.createElement('script')
    script.src = 'https://example.com/steal.js'
    document.head.append(script)
  })

  await expect.poll(() => errors.join()).toMatch(/Content Security Policy/)
})

test('a program that fails is noticed', async ({ page }) => {
  const errors = errorsOf(page)

  await page.evaluate(
    () =>
      void setTimeout(() => {
        throw new Error('it broke')
      }),
  )

  await expect.poll(() => errors).toEqual(['it broke'])
})
