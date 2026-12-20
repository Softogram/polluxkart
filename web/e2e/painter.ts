import type { Page } from '@playwright/test'

/** A picture that the browser paints, with a thing in the middle. */
export async function painted(
  page: Page,
  type: string,
  width: number,
  height: number,
): Promise<Buffer> {
  const url = await page.evaluate(
    ([type, width, height]) => {
      const canvas = Object.assign(document.createElement('canvas'), { width, height })
      const painter = canvas.getContext('2d')!
      painter.fillStyle = '#123456'
      painter.fillRect(width / 4, height / 4, width / 2, height / 2)
      return canvas.toDataURL(type)
    },
    [type, width, height] as const,
  )
  return Buffer.from(url.slice(url.indexOf(',') + 1), 'base64')
}
