import type { components } from '@/lib/api/schema'

export type PictureFile = components['schemas']['PictureFile']

interface Props {
  /** The same picture in several sizes, the smallest first. */
  files: PictureFile[]
  /** What is to be seen on it. Empty when the text beside it says the same. */
  alt: string
  /** How wide it is on the page, such as "(min-width: 1024px) 25vw, 50vw". */
  sizes: string
  /** For the one picture that a page is about. All others wait until somebody is about to see them. */
  first?: boolean
  className?: string
}

/**
 * The files of a picture as the browser chooses among them: the largest as `src`, and each by its longer side.
 * Wherever the picture stands whole, its longer side fills at most the width of its place, also when that is the
 * height, so `sizes` names that width.
 */
export function filesOf(files: PictureFile[]) {
  const largest = files.at(-1)!
  return {
    src: largest.address,
    srcSet: files
      .map(({ address, width, height }) => `${address} ${Math.max(width, height)}w`)
      .join(', '),
    width: largest.width,
    height: largest.height,
  }
}

/**
 * A picture of a product, whole and on white, whatever its shape. The browser takes the smallest file that
 * looks sharp. They are ready in our storage, so next/image has nothing to do here.
 */
export function ProductPicture({ files, alt, sizes, first = false, className = '' }: Props) {
  return (
    // eslint-disable-next-line @next/next/no-img-element
    <img
      {...filesOf(files)}
      sizes={sizes}
      alt={alt}
      loading={first ? 'eager' : 'lazy'}
      fetchPriority={first ? 'high' : 'auto'}
      decoding="async"
      className={`aspect-square bg-background object-contain ${className}`}
    />
  )
}
