import {
  ChevronRight,
  IndianRupee,
  MapPin,
  PackageOpen,
  ReceiptText,
  type LucideIcon,
} from 'lucide-react'
import { ProductGrid } from '@/components/product/ProductCard'
import { Message } from '@/components/states/Message'
import { CategoryFace, FaceDrawings } from '@/components/store/CategoryFace'
import { CategoryLink } from '@/components/store/CategoryLink'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { LINK } from '@/components/ui/TextLink'
import { catalogApi } from '@/lib/api/catalog'
import { unwrap } from '@/lib/api/errors'
import { countOf } from '@/lib/counts'
import { ratingsOf } from '@/lib/reviews'
import { SHOP_NAME } from '@/lib/shop'
import { shownCategories, type ShownCategory } from '@/lib/shown-categories'

/** Fills rows of two, three and four. */
const NEWEST = 12

/** The first row of tiles on a laptop, which is on the first screen everywhere. */
const SEEN_FIRST = 3

/** Only what is true for every product. */
const PROMISES: { icon: LucideIcon; title: string; text: string }[] = [
  {
    icon: ReceiptText,
    title: 'A GST invoice with every order',
    text: 'It says what you paid, and how much of it is tax.',
  },
  {
    icon: IndianRupee,
    title: 'Prices with all taxes',
    text: 'And never above the MRP.',
  },
  {
    icon: MapPin,
    title: 'The country of origin on every product',
    text: 'You see it before you buy.',
  },
]

/** The shop window that the owner picked (#407): a soft gradient with the categories, then what is new. */
export default async function HomePage() {
  const [categories, newest] = await Promise.all([
    shownCategories(),
    unwrap(catalogApi('home').GET('/api/v1/products', { params: { query: { size: NEWEST } } })),
  ])
  const ratings = await ratingsOf(newest.items, { isKept: true })
  const isEmpty = newest.items.length === 0
  return (
    <main>
      <div className="gradient-hero">
        <div className={`${PAGE_WIDTH} space-y-5 pt-6 pb-8 sm:pt-10 sm:pb-14`}>
          <div className="flex items-end justify-between gap-8">
            <div className="space-y-3">
              <h1 className="text-3xl font-bold sm:text-4xl">Electronics online in India</h1>
              <p className="sm:text-lg">{SHOP_NAME} is a shop run by a family business.</p>
            </div>
            {!isEmpty && (
              <a
                href="#newest"
                className={`hidden min-h-11 shrink-0 items-center gap-1 text-sm font-medium lg:inline-flex ${LINK}`}
              >
                See what is new
                <ChevronRight aria-hidden className="size-4" />
              </a>
            )}
          </div>
          {!isEmpty && <Categories categories={categories} />}
        </div>
      </div>
      <div className={`${PAGE_WIDTH} space-y-10 py-8 sm:space-y-14 sm:py-12`}>
        {isEmpty ? (
          <Message icon={PackageOpen} title="Our first products are coming">
            <p className="text-muted-foreground">
              The shop is new, and its shelves are still empty. Please come back soon.
            </p>
          </Message>
        ) : (
          <section aria-labelledby="newest" className="space-y-5">
            <h2 id="newest" className="text-2xl font-semibold">
              New in the shop
            </h2>
            {/* Below the tiles, so none of its pictures is the first to load. */}
            <ProductGrid products={newest.items} ratings={ratings} heading="h3" />
          </section>
        )}
        <Promises />
      </div>
    </main>
  )
}

/**
 * The tiles of the pick (#407): three in a row, two on a phone. Each shows its picture or icon, its name and its
 * number of products on sale, and on a laptop the categories inside it. A long name takes the lines that it needs,
 * and one or two tiles keep their size.
 */
function Categories({ categories }: { categories: ShownCategory[] }) {
  return (
    <section aria-labelledby="by-category" className="space-y-5">
      <h2 id="by-category" className="text-2xl font-semibold">
        Shop by category
      </h2>
      <FaceDrawings categories={categories} place="tile" />
      <ul className="grid grid-cols-2 gap-3 sm:grid-cols-3 sm:gap-5">
        {categories.map((category, place) => (
          <li
            key={category.slug}
            className="group relative flex min-w-0 flex-col overflow-hidden rounded-xl border border-border bg-card pb-3 hover-lift sm:pb-4"
          >
            <CategoryFace
              category={category}
              place="tile"
              isSeenFirst={place < SEEN_FIRST}
              first={place === 0}
            />
            {/* Each part keeps its own room at the sides, so the tile needs no box around them (#437). */}
            <h3 className="px-3 pt-3 text-base font-semibold break-words sm:px-5 sm:pt-4 sm:text-xl">
              {/* The whole tile can be pressed, so the name needs no room of its own for a thumb, and a screen
                  reader says only the name. */}
              <CategoryLink
                category={category}
                className="decoration-primary-dark decoration-2 underline-offset-4 group-hover:underline after:absolute after:inset-0 after:rounded-xl"
              />
            </h3>
            <p className="px-3 text-sm text-muted-foreground sm:px-5">
              {countOf(category.products, 'product')}
            </p>
            {category.inside.length > 0 && (
              // Above the tile's link, and only where there is room for them.
              <ul
                aria-label={`Inside ${category.name}`}
                className="relative mt-1 hidden flex-wrap gap-x-4 px-5 lg:flex"
              >
                {category.inside.map((inner) => (
                  <li key={inner.slug} className="min-w-0">
                    <CategoryLink
                      category={inner}
                      className={`inline-flex min-h-11 items-center text-sm break-words ${LINK}`}
                    />
                  </li>
                ))}
              </ul>
            )}
          </li>
        ))}
      </ul>
    </section>
  )
}

function Promises() {
  return (
    <section aria-labelledby="promises" className="space-y-4">
      <h2 id="promises" className="text-2xl font-semibold">
        What you can count on
      </h2>
      <ul className="grid gap-4 sm:grid-cols-3">
        {PROMISES.map(({ icon: Icon, title, text }) => (
          <li key={title} className="flex gap-3">
            <span className="self-start rounded-full bg-secondary p-2.5 text-secondary-foreground">
              <Icon aria-hidden className="size-5" />
            </span>
            <div>
              <h3 className="font-body text-sm font-semibold">{title}</h3>
              <p className="text-sm">{text}</p>
            </div>
          </li>
        ))}
      </ul>
    </section>
  )
}
