import { ChevronRight, Heart, Menu as MenuIcon } from 'lucide-react'
import Link from 'next/link'
import { Logo } from '@/components/brand/Logo'
import { CartDrawer } from '@/components/cart/CartDrawer'
import { buttonStyle } from '@/components/ui/Button'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { countOf } from '@/lib/counts'
import { SHOP_NAME } from '@/lib/shop'
import type { ShownCategory } from '@/lib/shown-categories'
import { AccountLink } from './AccountLink'
import { CategoryFace, FaceDrawings } from './CategoryFace'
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
              width="menu"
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

/** A row of the menu, which turns lime under the mouse, as the first version's did. */
const ROW = 'group/row flex rounded-lg px-2 hover:bg-accent hover:text-accent-foreground'
const COUNT = 'text-sm text-muted-foreground group-hover/row:text-accent-foreground'
/**
 * The button beside a row, which looks as a ghost button of `buttonStyle` does: 44 pixels, lime under the mouse. It
 * takes only what a summary needs, because it stands in every row of every page (#437).
 */
const INSIDE =
  'absolute top-3.5 right-0 flex size-11 cursor-pointer list-none items-center justify-center rounded-md transition-colors hover:bg-accent hover:text-accent-foreground [&::-webkit-details-marker]:hidden'

/**
 * Every category with its picture or icon and its number of products on sale, as the owner picked (#407). A button
 * beside a category opens the categories inside it. It is the browser's own, so it works without our script, as
 * the rest of the menu does.
 */
function Menu({ categories }: { categories: ShownCategory[] }) {
  return (
    <nav aria-label="All categories">
      <FaceDrawings categories={categories} place="menu" />
      <ul>
        {categories.map((category) => (
          <li key={category.slug} className="relative border-b border-border py-2">
            <CategoryLink
              category={category}
              className={`items-center gap-3 ${ROW} ${category.inside.length > 0 ? 'mr-12' : ''}`}
            >
              <CategoryFace category={category} place="menu" />
              {/* The number stands on a line of its own inside the name's box, so the row needs no box around
                  both (#437). */}
              <span className="min-w-0 py-1 font-medium break-words">
                {category.name}{' '}
                <span className={`block font-normal ${COUNT}`}>
                  {countOf(category.products, 'product')}
                </span>
              </span>
            </CategoryLink>
            {category.inside.length > 0 && (
              <details className="group/inside">
                <summary aria-label={`Inside ${category.name}`} className={INSIDE}>
                  <ChevronRight
                    aria-hidden
                    className="size-4 transition-transform group-open/inside:rotate-90"
                  />
                </summary>
                <ul className="mt-1 ml-19">
                  {category.inside.map((inner) => (
                    <li key={inner.slug}>
                      <CategoryLink
                        category={inner}
                        className={`min-h-11 items-center justify-between gap-3 text-sm ${ROW}`}
                      >
                        <span className="min-w-0 break-words">{inner.name}</span>{' '}
                        <span className={COUNT}>
                          {inner.products.toLocaleString('en-IN')}
                          <span className="sr-only">
                            {' '}
                            {inner.products === 1 ? 'product' : 'products'}
                          </span>
                        </span>
                      </CategoryLink>
                    </li>
                  ))}
                </ul>
              </details>
            )}
          </li>
        ))}
      </ul>
    </nav>
  )
}
