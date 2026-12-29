import { Heart, Menu as MenuIcon } from 'lucide-react'
import Link from 'next/link'
import { Logo } from '@/components/brand/Logo'
import { CartDrawer } from '@/components/cart/CartDrawer'
import { buttonStyle } from '@/components/ui/Button'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { SHOP_NAME } from '@/lib/shop'
import type { ShownCategory } from '@/lib/shown-categories'
import { AccountLink } from './AccountLink'
import { CategoryLink } from './CategoryLink'
import { SearchBox } from './SearchBox'
import { PanelButton, SidePanel } from './SidePanel'

/** The side menu, which a button in each row can open. */
const MENU = 'menu-of-categories'

/**
 * The shop window that the owner picked (#407). On a laptop two rows: the logo, the search and what belongs to the
 * visitor, then "All categories" and the categories by name. On a phone one row with the icons, and the search
 * below. A laptop has room, so there the header stays in sight.
 */
export function ShopHeader({ categories }: { categories: ShownCategory[] }) {
  const hasMenu = categories.length > 0
  return (
    <header className="border-b border-border bg-background lg:sticky lg:top-0 lg:z-10">
      <div
        className={`${PAGE_WIDTH} flex flex-wrap items-center gap-x-2 gap-y-1 py-2 lg:flex-nowrap lg:gap-x-6 lg:py-3`}
      >
        {hasMenu && (
          // The icon lines up with the edge of the page, and not the space around it. On a laptop only the panel
          // stays here, which takes no room.
          <div className="-ml-3 lg:contents">
            <SidePanel
              id={MENU}
              title="Categories"
              button={<MenuIcon aria-hidden />}
              label="Categories"
              buttonOnPhoneOnly
            >
              <Menu categories={categories} />
            </SidePanel>
          </div>
        )}
        <Link
          href="/"
          aria-label={`${SHOP_NAME} home`}
          className="inline-flex min-h-11 shrink-0 items-center"
        >
          <Logo />
        </Link>
        <div className="order-last w-full lg:order-none lg:w-auto lg:grow">
          <SearchBox />
        </div>
        <div className="-mr-3 ml-auto flex justify-end gap-1 lg:mr-0">
          {/* As wide as its longest text, so that nothing moves when the name arrives. */}
          <div className="flex justify-end lg:w-38">
            <AccountLink />
          </div>
          <div className="hidden lg:block">
            <Link
              href="/account/wishlist"
              prefetch={false}
              className={buttonStyle({ kind: 'ghost' })}
            >
              <Heart aria-hidden />
              Wishlist
            </Link>
          </div>
          <CartDrawer />
        </div>
      </div>
      {hasMenu && (
        <div className="hidden border-t border-border lg:block">
          <div className={`${PAGE_WIDTH} flex items-center gap-4 py-2`}>
            <PanelButton panel={MENU} kind="secondary">
              <MenuIcon aria-hidden />
              All categories
            </PanelButton>
            {/* Too many to fit scroll sideways inside the row, so the page never gets wider. */}
            <nav aria-label="Categories" className="min-w-0 overflow-x-auto">
              <ul className="flex">
                {categories.map((category) => (
                  <li key={category.slug} className="shrink-0">
                    <CategoryLink
                      category={category}
                      className="inline-flex min-h-11 items-center px-3 text-sm font-medium whitespace-nowrap underline-offset-4 -outline-offset-2 hover:underline"
                    />
                  </li>
                ))}
              </ul>
            </nav>
          </div>
        </div>
      )}
    </header>
  )
}

const ROW =
  'flex min-h-11 items-center rounded-md px-3 py-2 text-sm break-words hover:bg-accent hover:text-accent-foreground'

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
