import { Check } from 'lucide-react'
import Link from 'next/link'
import {
  choicesOf,
  otherVersions,
  pageOfProduct,
  type ShownProduct,
  type Version,
} from '@/lib/product-page'

/** For a version from before its category asked for this choice. */
const OTHER = 'Other'

/**
 * What somebody can choose, such as the colour. Each choice is a link to a version that we sell, so it works
 * without our script, and others can be sent there.
 */
export function VersionChoices({ product, version }: { product: ShownProduct; version: Version }) {
  return product.options.map(({ key, label }) => {
    const now = version.options[key]
    const others = otherVersions(product, version, key)
    return (
      <div key={key} role="group" aria-label={label} className="space-y-2">
        <p className="text-sm">
          {label}: <span className="font-medium">{now ?? OTHER}</span>
        </p>
        {others.length > 1 && (
          <ul className="flex flex-wrap gap-2">
            {others.map(({ value, version: other, changed }) => {
              const isChosen = value === now
              return (
                <li key={value ?? ''} className="flex">
                  <Link
                    href={pageOfProduct(product.slug, choicesOf(product, other))}
                    replace
                    scroll={false}
                    prefetch={false}
                    aria-current={isChosen ? 'true' : undefined}
                    className={`inline-flex min-h-11 items-center gap-2 rounded-md border px-4 py-2 text-sm break-words transition-colors ${
                      isChosen
                        ? 'border-primary bg-secondary text-secondary-foreground'
                        : 'border-input hover:bg-accent hover:text-accent-foreground'
                    }`}
                  >
                    {isChosen && <Check aria-hidden className="size-4 shrink-0" />}
                    <span>
                      <span className="font-medium">{value ?? OTHER}</span>
                      {changed.length > 0 && (
                        <span className="block text-xs">with {changed.join(', ')}</span>
                      )}
                    </span>
                  </Link>
                </li>
              )
            })}
          </ul>
        )}
      </div>
    )
  })
}
