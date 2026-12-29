import Link from 'next/link'
import { Logo } from '@/components/brand/Logo'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import type { ShownSeller } from '@/lib/seller'
import type { ShownCategory } from '@/lib/shown-categories'
import { CategoryLink } from './CategoryLink'
import { SellerDetails } from './SellerDetails'

const ROW = 'flex min-h-11 items-center text-sm hover:underline'

/**
 * Sage, as the owner picked (#407). Who sells comes first, whole, on a white card, once admins have typed all of
 * it in, and never half of it (#171); on a phone the logo stands above it. It leads only to pages that exist, and
 * says only what is true. The pages about the law join with #170.
 */
export function ShopFooter({
  categories,
  seller,
}: {
  categories: ShownCategory[]
  seller: ShownSeller | null
}) {
  return (
    <footer className="mt-12 bg-secondary text-secondary-foreground">
      <div
        className={`${PAGE_WIDTH} grid gap-8 py-8 lg:grid-cols-5 lg:gap-x-8 lg:gap-y-10 lg:py-10`}
      >
        <div className="space-y-3 lg:col-span-2">
          <Logo size="small" />
          <p className="max-w-80 text-sm">
            An electronics shop, run by a family business in India. Every order comes with a GST
            invoice.
          </p>
        </div>
        {/* First on a laptop. Nothing above it can be reached with the keyboard, so Tab keeps the same order. */}
        {seller && (
          <div className="lg:order-first lg:col-span-5">
            <SellerDetails seller={seller} />
          </div>
        )}
        <nav aria-label="Footer" className="grid grid-cols-2 gap-8 lg:col-span-3 lg:grid-cols-3">
          {categories.length > 0 && (
            <div className="min-w-0 lg:col-span-2">
              <h2 className="text-sm font-semibold">What we sell</h2>
              <ul className="lg:grid lg:grid-cols-2 lg:gap-x-6">
                {categories.map((category) => (
                  <li key={category.slug}>
                    <CategoryLink category={category} className={`break-words ${ROW}`} />
                  </li>
                ))}
              </ul>
            </div>
          )}
          <div>
            <h2 className="text-sm font-semibold">Your account</h2>
            <ul>
              <li>
                <Link href="/account" prefetch={false} className={ROW}>
                  My account
                </Link>
              </li>
              <li>
                <Link href="/account/addresses" prefetch={false} className={ROW}>
                  Your addresses
                </Link>
              </li>
              <li>
                <Link href="/account/wishlist" prefetch={false} className={ROW}>
                  Your wishlist
                </Link>
              </li>
            </ul>
          </div>
        </nav>
      </div>
    </footer>
  )
}
