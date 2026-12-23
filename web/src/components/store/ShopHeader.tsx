import { Menu as MenuIcon } from 'lucide-react'
import Link from 'next/link'
import { Logo } from '@/components/brand/Logo'
import { CartDrawer } from '@/components/cart/CartDrawer'
import { SHOP_NAME } from '@/lib/shop'
import type { ShownCategory } from '@/lib/shown-categories'
import { AccountLink } from './AccountLink'
import { CategoryLink } from './CategoryLink'
import { SearchBox } from './SearchBox'
import { SidePanel } from './SidePanel'

/** On a phone the search has a row of its own. A laptop has room, so there the header stays in sight. */
export function ShopHeader({ categories }: { categories: ShownCategory[] }) {
  return (
    <header className="border-b border-border bg-background lg:sticky lg:top-0 lg:z-10">
      <div className="mx-auto flex max-w-5xl flex-wrap items-center gap-x-2 gap-y-1 px-4 py-2 lg:flex-nowrap lg:gap-x-6">
        {categories.length > 0 && (
          // The icon lines up with the edge of the page, and not the space around it.
          <div className="-ml-4">
            <SidePanel title="Categories" button={<MenuButton />}>
              <Menu categories={categories} />
            </SidePanel>
          </div>
        )}
        <Link
          href="/"
          aria-label={`${SHOP_NAME} home`}
          className="inline-flex min-h-11 items-center"
        >
          <Logo />
        </Link>
        <div className="order-last w-full lg:order-none lg:w-auto lg:grow">
          <SearchBox />
        </div>
        {/* As wide as its longest text, so that nothing moves when the name arrives. */}
        <div className="-mr-4 ml-auto flex justify-end gap-1 lg:w-auto">
          <div className="flex justify-end lg:w-38">
            <AccountLink />
          </div>
          <CartDrawer />
        </div>
      </div>
    </header>
  )
}

const ROW =
  'flex min-h-11 items-center rounded-md px-3 py-2 text-sm break-words hover:bg-accent hover:text-accent-foreground'

function MenuButton() {
  return (
    <>
      <MenuIcon aria-hidden />
      <span className="sr-only sm:not-sr-only">Categories</span>
    </>
  )
}

function Menu({ categories }: { categories: ShownCategory[] }) {
  return (
    <nav aria-label="All categories">
      <ul>
        {categories.map((category) => (
          <li key={category.slug}>
            <CategoryLink category={category} className={`font-medium ${ROW}`} />
            {category.inside.length > 0 && (
              <ul className="ml-3 border-l border-border pl-1">
                {category.inside.map((inner) => (
                  <li key={inner.slug}>
                    <CategoryLink category={inner} className={ROW} />
                  </li>
                ))}
              </ul>
            )}
          </li>
        ))}
      </ul>
    </nav>
  )
}
