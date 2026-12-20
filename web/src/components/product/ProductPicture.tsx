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
 * A picture of a product, whole and on white, whatever its shape. The browser takes the smallest file that
 * looks sharp. They are ready in our storage, so next/image has nothing to do here.
 */
export function ProductPicture({ files, alt, sizes, first = false, className = '' }: Props) {
  const largest = files.at(-1)!
  // It stands in a square, so its longer side fills the place, also when that is the height.
  const offered = files.map(
    ({ address, width, height }) => `${address} ${Math.max(width, height)}w`,
  )
  return (
    // eslint-disable-next-line @next/next/no-img-element
    <img
      src={largest.address}
      srcSet={offered.join(', ')}
      sizes={sizes}
      width={largest.width}
      height={largest.height}
      alt={alt}
      loading={first ? 'eager' : 'lazy'}
      fetchPriority={first ? 'high' : 'auto'}
      decoding="async"
      className={`aspect-square bg-background object-contain ${className}`}
    />
  )
}
