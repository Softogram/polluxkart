import { beforeEach, vi } from 'vitest'

/**
 * What the browser was handed to save, and under which name, during each test of a file. jsdom cannot download, so a
 * click on a link only writes down what it would have saved.
 */
export function savedFiles() {
  const saved: { name: string; address: string; file: Blob }[] = []
  const revoked: string[] = []

  beforeEach(() => {
    saved.length = 0
    revoked.length = 0
    const files = new Map<string, Blob>()
    vi.spyOn(URL, 'createObjectURL').mockImplementation((file) => {
      const address = `blob:shop/${files.size + 1}`
      files.set(address, file as Blob)
      return address
    })
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation((address) => {
      revoked.push(address)
    })
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      saved.push({ name: this.download, address: this.href, file: files.get(this.href)! })
    })
  })

  return { saved, revoked }
}
