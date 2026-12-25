/** How long the browser holds the file for the download, which some browsers start a moment later. */
const HELD_FOR_MS = 40_000

/** Hands a file to the browser to save, the way a link with a download name does. */
export function save(file: Blob, name: string) {
  const address = URL.createObjectURL(file)
  const link = document.createElement('a')
  link.href = address
  link.download = name
  document.body.append(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(address), HELD_FOR_MS)
}
