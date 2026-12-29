import Link from 'next/link'
import { Logo } from '@/components/brand/Logo'
import type { ShownSeller } from '@/lib/seller'
import type { ShownCategory } from '@/lib/shown-categories'
import { CategoryLink } from './CategoryLink'
import { SellerDetails } from './SellerDetails'

const ROW = 'flex min-h-11 items-center text-sm hover:underline'

/**
 * It leads only to pages that exist, and says only what is true. The pages about the law join with #170. Who
 * sells stands below the links once admins have typed all of it in, and never half of it (#171).
 */
export function ShopFooter({
  categories,
  seller,
}: {
  categories: ShownCategory[]
  seller: ShownSeller | null
}) {
  return (
    <footer className="mt-12 border-t border-border">
      <div className="mx-auto grid max-w-5xl gap-8 px-4 py-8 sm:grid-cols-2">
        <div className="space-y-3">
          <Logo size="small" />
          <p className="max-w-sm text-sm">
            An electronics shop, run by a family business in India. Every order comes with a GST
            invoice.
          </p>
        </div>
        <nav aria-label="Footer" className="grid grid-cols-2 gap-4">
          {categories.length > 0 && (
            <div>
              <h2 className="text-sm font-semibold">What we sell</h2>
              <ul>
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
      {seller && <SellerDetails seller={seller} />}
    </footer>
  )
}
