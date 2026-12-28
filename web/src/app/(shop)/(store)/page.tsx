import { IndianRupee, MapPin, PackageOpen, ReceiptText, type LucideIcon } from 'lucide-react'
import { ProductGrid } from '@/components/product/ProductCard'
import { Message } from '@/components/states/Message'
import { CategoryLink } from '@/components/store/CategoryLink'
import { catalogApi } from '@/lib/api/catalog'
import { unwrap } from '@/lib/api/errors'
import { ratingsOf } from '@/lib/reviews'
import { SHOP_NAME } from '@/lib/shop'
import { shownCategories, type ShownCategory } from '@/lib/shown-categories'

/** Fills rows of two, three and four. */
const NEWEST = 12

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

export default async function HomePage() {
  const [categories, newest] = await Promise.all([
    shownCategories(),
    unwrap(catalogApi('home').GET('/api/v1/products', { params: { query: { size: NEWEST } } })),
  ])
  const ratings = await ratingsOf(newest.items, { isKept: true })
  return (
    <main className="mx-auto max-w-5xl space-y-12 px-4 py-6">
      <div className="space-y-2 rounded-xl gradient-hero px-4 py-8 sm:px-8 sm:py-12">
        <h1 className="text-3xl font-bold sm:text-4xl">Electronics online in India</h1>
        <p>{SHOP_NAME} is a shop run by a family business.</p>
      </div>
      {newest.items.length === 0 ? (
        <Message icon={PackageOpen} title="Our first products are coming">
          <p className="text-muted-foreground">
            The shop is new, and its shelves are still empty. Please come back soon.
          </p>
        </Message>
      ) : (
        <>
          <Categories categories={categories} />
          <section aria-labelledby="newest" className="space-y-4">
            <h2 id="newest" className="text-2xl font-semibold">
              New in the shop
            </h2>
            <ProductGrid products={newest.items} ratings={ratings} heading="h3" first />
          </section>
        </>
      )}
      <Promises />
    </main>
  )
}

function Categories({ categories }: { categories: ShownCategory[] }) {
  return (
    <section aria-labelledby="by-category" className="space-y-4">
      <h2 id="by-category" className="text-2xl font-semibold">
        Shop by category
      </h2>
      <ul className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
        {categories.map((category) => (
          <li
            key={category.slug}
            className="relative rounded-lg border border-border bg-card px-4 py-2 hover-lift"
          >
            {/* The whole tile can be pressed, and a screen reader says only the name. */}
            <CategoryLink
              category={category}
              className="flex min-h-11 items-center font-medium break-words after:absolute after:inset-0"
            />
            {category.inside.length > 0 && (
              <p className="line-clamp-2 pb-2 text-sm text-muted-foreground">
                {category.inside.map(({ name }) => name).join(', ')}
              </p>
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
