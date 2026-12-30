import { filesOf } from '@/components/product/ProductPicture'
import { ICONS, PARCEL } from '@/lib/category-icons'
import type { ShownCategory } from '@/lib/shown-categories'

/**
 * The two places where a category shows its face (#407): a tile of the front page, 136 pixels high on a phone and
 * 236 on a laptop, and a row of the menu, 56 pixels square. A tablet keeps the phone's height, because its three
 * tiles in a row are no wider than a phone's two.
 *
 * The picture or the drawing is the sage box itself, and its padding leaves the sage around it: an icon of 56 or 80
 * pixels in a tile (136 less twice 40, 236 less twice 78), and of 28 in the menu (56 less twice 14). One element
 * fewer for each face, because each category stands twice in the front page (#437).
 */
const PLACES = {
  tile: {
    picture: 'h-34 w-full p-1 lg:h-59 lg:p-2',
    drawing: 'h-34 w-full py-10 lg:h-59 lg:py-19.5',
    // As wide as a tile: a third of the page, or half of it on a phone. A picture that stands whole fills at most
    // that width.
    sizes: '(min-width: 1280px) 376px, (min-width: 640px) 33vw, 50vw',
  },
  menu: {
    picture: 'size-14 shrink-0 rounded-lg p-1',
    drawing: 'size-14 shrink-0 rounded-lg p-3.5',
    sizes: '48px',
  },
}

type Place = keyof typeof PLACES
type Look = Pick<ShownCategory, 'icon' | 'picture'>
type Drawn = NonNullable<ShownCategory['icon']> | 'PARCEL'

/** What a face without a picture draws. */
const drawnFor = ({ icon }: Look): Drawn => icon ?? 'PARCEL'

/** Where a place keeps the drawing of an icon. The menu and the tiles each have their own, once in a page. */
export const drawingId = (place: Place, drawn: Drawn) => `face-${place}-${drawn.toLowerCase()}`

/**
 * Each icon that the faces of one place draw, once, for all of them to point at. A shop of 150 categories draws a
 * face in its menu and in its tiles for each, and the whole drawing in each face made the front page twice as large
 * (#437). Without a picture, a face is now a pointer to one of these.
 */
export function FaceDrawings({ categories, place }: { categories: Look[]; place: Place }) {
  const drawn = [...new Set(categories.filter(({ picture }) => !picture).map(drawnFor))]
  if (drawn.length === 0) return null
  return (
    <svg aria-hidden className="absolute size-0 overflow-hidden">
      {drawn.map((name) => {
        // The same drawings for everybody, taken from the list and never made anew.
        const Drawing = name === 'PARCEL' ? PARCEL : ICONS[name].Drawing
        return (
          <symbol key={name} id={drawingId(place, name)} viewBox="0 0 24 24">
            <Drawing strokeWidth={1.5} />
          </symbol>
        )
      })}
    </svg>
  )
}

interface Props {
  category: Look
  place: Place
  /** The picture is on the first screen, so it does not wait until somebody scrolls to it. */
  isSeenFirst?: boolean
  /** The one picture that the page is about, which the browser loads before every other. */
  first?: boolean
}

/**
 * A category's picture, whole on sage, whatever its shape; its icon, until it has a picture; or the parcel, when it
 * has neither. The icon is drawn by the `FaceDrawings` of its place. The box keeps its size while the picture loads,
 * so nothing moves. The name stands right beside it and says the same, so the face has no text of its own (#436).
 */
export function CategoryFace({ category, place, isSeenFirst, first }: Props) {
  const { picture: pictured, drawing, sizes } = PLACES[place]
  const { picture } = category
  return picture ? (
    // eslint-disable-next-line @next/next/no-img-element
    <img
      {...filesOf(picture.files)}
      sizes={sizes}
      alt=""
      loading={first || isSeenFirst ? 'eager' : 'lazy'}
      fetchPriority={first ? 'high' : 'auto'}
      decoding="async"
      className={`bg-secondary object-contain ${pictured}`}
    />
  ) : (
    <svg
      aria-hidden
      viewBox="0 0 24 24"
      className={`bg-secondary text-secondary-foreground ${drawing}`}
    >
      <use href={`#${drawingId(place, drawnFor(category))}`} />
    </svg>
  )
}
