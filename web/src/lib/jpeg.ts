/** What every browser can read. A drawing made of text (SVG) is missing, because it can hold a program. */
export const READABLE = ['image/jpeg', 'image/png', 'image/webp', 'image/avif']

/** The longer side in pixels. The API refuses less than the first, and keeps no more than 1280. */
const MIN_SIDE = 640
const MAX_SIDE = 1600

/** What is wrong with a file. The message is for the person who chose it. */
export class NoPicture extends Error {}

/**
 * Makes a JPEG of a picture of any kind, and makes it smaller. So a photo of 12 MB from a phone is sent in
 * a moment, and what the phone wrote into it, such as the place, stays at home.
 */
export async function asJpeg(file: File): Promise<Blob> {
  const picture = READABLE.includes(file.type)
    ? await createImageBitmap(file).catch(() => null)
    : null
  if (!picture)
    throw new NoPicture('This is no picture that we can read. Use JPEG, PNG, WebP or AVIF.')

  const longer = Math.max(picture.width, picture.height)
  if (longer < MIN_SIDE) {
    throw new NoPicture(
      'It is too small and would look blurred. One side needs at least 640 pixels.',
    )
  }
  const scale = Math.min(1, MAX_SIDE / longer)
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(picture.width * scale))
  canvas.height = Math.max(1, Math.round(picture.height * scale))
  const painter = canvas.getContext('2d')!
  // A JPEG cannot be transparent, and without this those parts would be black.
  painter.fillStyle = 'white'
  painter.fillRect(0, 0, canvas.width, canvas.height)
  painter.imageSmoothingQuality = 'high'
  painter.drawImage(picture, 0, 0, canvas.width, canvas.height)
  picture.close()
  return new Promise((resolve, reject) =>
    canvas.toBlob(
      (jpeg) => (jpeg ? resolve(jpeg) : reject(new NoPicture('This picture cannot be read.'))),
      'image/jpeg',
      0.92,
    ),
  )
}
