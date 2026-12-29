import { filesOf } from '@/components/product/ProductPicture'
import { ICONS, PARCEL } from '@/lib/category-icons'
import type { ShownCategory } from '@/lib/shown-categories'

/**
 * The two places where a category shows its face (#407): a tile of the front page, 136 pixels high on a phone and
 * 236 on a laptop, and a row of the menu, 56 pixels square. A tablet keeps the phone's height, because its three
 * tiles in a row are no wider than a phone's two.
 */
const PLACES = {
  tile: {
    box: 'h-34 p-1 lg:h-59 lg:p-2',
    icon: 'size-14 lg:size-20',
    // As wide as a tile: a third of the page, or half of it on a phone. A picture that stands whole fills at most
    // that width.
    sizes: '(min-width: 1280px) 376px, (min-width: 640px) 33vw, 50vw',
  },
  menu: { box: 'size-14 shrink-0 rounded-lg p-1', icon: 'size-7', sizes: '48px' },
}

interface Props {
  category: Pick<ShownCategory, 'icon' | 'picture'>
  place: keyof typeof PLACES
  /** The picture is on the first screen, so it does not wait until somebody scrolls to it. */
  isSeenFirst?: boolean
  /** The one picture that the page is about, which the browser loads before every other. */
  first?: boolean
}

/**
 * A category's picture, whole on sage, whatever its shape; its icon, until it has a picture; or the parcel, when it
 * has neither. The box keeps its size while the picture loads, so nothing moves. The name stands right beside it
 * and says the same, so the picture has no text of its own (#436).
 */
export function CategoryFace({ category: { icon, picture }, place, isSeenFirst, first }: Props) {
  const { box, icon: drawn, sizes } = PLACES[place]
  // The same drawings for everybody, taken from the list and never made anew.
  const Drawing = icon ? ICONS[icon].Drawing : PARCEL
  return (
    <div className={`flex items-center justify-center bg-secondary ${box}`}>
      {picture ? (
        // eslint-disable-next-line @next/next/no-img-element
        <img
          {...filesOf(picture.files)}
          sizes={sizes}
          alt=""
          loading={first || isSeenFirst ? 'eager' : 'lazy'}
          fetchPriority={first ? 'high' : 'auto'}
          decoding="async"
          className="size-full object-contain"
        />
      ) : (
        <Drawing aria-hidden strokeWidth={1.5} className={`text-secondary-foreground ${drawn}`} />
      )}
    </div>
  )
}
