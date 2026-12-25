import type { Page } from '@playwright/test'
import { expect, test } from './shop'

/**
 * What our own code tells about an error in a real browser (#178). Each test takes something away from the browser
 * that our code needs, and nothing personal may be in the report, wherever the address of the page has it.
 */
const EMAIL = 'asha.verma@example.com'
const PAGE = `/search?q=${encodeURIComponent(EMAIL)}#${EMAIL}`

/** Every report that leaves this page, with what our API answered. */
function reportsOf(page: Page) {
  const reports: Promise<{ body: string; status: number }>[] = []
  page.on('request', (request) => {
    if (!request.url().endsWith('/api/v1/error-reports')) return
    const body = request.postData() ?? ''
    reports.push(request.response().then((answer) => ({ body, status: answer?.status() ?? 0 })))
  })
  return reports
}

async function onlyReport(reports: ReturnType<typeof reportsOf>): Promise<unknown> {
  await expect.poll(() => reports.length).toBe(1)
  const { body, status } = await reports[0]!
  expect(status).toBe(204)
  expect(body).not.toMatch(/asha|verma|example/i)
  return JSON.parse(body)
}

const report = (name: string) => ({
  where: 'BROWSER',
  name,
  code: null,
  page: '/search',
  frames: expect.arrayContaining([
    {
      function: expect.any(String),
      file: expect.stringMatching(/^\/_next\/static\/.+\.js$/),
      line: expect.any(Number),
      column: expect.any(Number),
    },
  ]),
})

test.describe('an error while somebody uses a page', () => {
  test.use({ expectedErrors: [/showModal/] })

  test('is reported, and the page stays', async ({ page }) => {
    await page.addInitScript(() => Reflect.deleteProperty(HTMLDialogElement.prototype, 'showModal'))
    const reports = reportsOf(page)
    await page.goto(PAGE)

    await page.getByRole('button', { name: 'Categories' }).click()

    expect(await onlyReport(reports)).toEqual(report('TypeError'))
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Results for')
  })
})

test.describe('an error that takes the page away', () => {
  test.use({ expectedErrors: [/ResizeObserver/] })

  test('is reported once, and the shopper reads our sentence', async ({ page }) => {
    await page.addInitScript(() => Reflect.deleteProperty(window, 'ResizeObserver'))
    const reports = reportsOf(page)
    await page.goto(PAGE)

    await expect(page.getByText('Something went wrong on our side.')).toBeVisible()

    expect(await onlyReport(reports)).toEqual(report('ReferenceError'))
  })
})
