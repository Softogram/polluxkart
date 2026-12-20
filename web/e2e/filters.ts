import type { Page } from '@playwright/test'

/** On a laptop they stand beside the products all the time. */
export const isBesideThePage = (page: Page) => page.viewportSize()!.width >= 1024

export const filterButton = (page: Page) => page.getByRole('button', { name: /^Filter and sort/ })

export async function openFilters(page: Page): Promise<void> {
  if (!isBesideThePage(page)) await filterButton(page).click()
}
