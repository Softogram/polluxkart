'use client'

import Link from 'next/link'
import { usePathname } from 'next/navigation'
import { useEffect } from 'react'
import { Button, buttonStyle } from '@/components/ui/Button'
import { choose, forgetRefusal, readAgain, useChoice, type Choice } from '@/lib/chosen-to-compare'
import { comparisonOf, MOST } from '@/lib/compare'

/** Where products stand that somebody can tick. Anywhere else the bar would be in the way. */
const WITH_PRODUCTS = /^\/($|c\/|brands\/|p\/|search$)/

/**
 * How many products are chosen, and the way to compare them. It stays at the bottom of the screen until the
 * page ends, so it never covers the footer. What the keyboard leads to stays above it, see the main layout.
 */
export function CompareBar() {
  const page = usePathname()
  const choice = useChoice()

  useEffect(() => {
    const returned = ({ persisted }: PageTransitionEvent) => {
      if (persisted) readAgain()
    }
    window.addEventListener('pageshow', returned)
    return () => window.removeEventListener('pageshow', returned)
  }, [])
  useEffect(() => forgetRefusal(), [page])

  const isShown = WITH_PRODUCTS.test(page) && choice !== null && choice.products.length > 0
  return (
    <section
      id={isShown ? 'compare-bar' : undefined}
      aria-label={isShown ? 'Compare' : undefined}
      className={isShown ? 'sticky bottom-0 z-10 border-t border-border bg-background' : undefined}
    >
      <div
        className={
          isShown
            ? 'mx-auto flex max-w-5xl flex-wrap items-center justify-end gap-x-4 px-4 py-2'
            : undefined
        }
      >
        {/* It is there before it says something. Otherwise a screen reader would miss the first time. */}
        <p
          role="status"
          className={`min-w-0 grow text-sm break-words ${choice?.refused ? 'basis-72' : 'basis-32'}`}
        >
          {isShown && inWords(choice)}
        </p>
        {isShown && (
          <div className="flex gap-2">
            <Button kind="ghost" onClick={() => choose(null, [])}>
              Clear
            </Button>
            {choice.products.length > 1 && (
              <Link href={comparisonOf(choice.products)} prefetch={false} className={buttonStyle()}>
                Compare
              </Link>
            )}
          </div>
        )}
      </div>
    </section>
  )
}

function inWords({ products, category, refused }: Choice): string {
  if (refused?.because === 'too many')
    return `No more than ${MOST} products fit side by side. Untick another one to add ${refused.name}.`
  if (refused?.because === 'other category')
    return `Only products of one category can be compared, and you chose from ${category!.name}. Clear your choice to begin with ${refused.name}.`
  return products.length === 1
    ? 'One product chosen. Tick another one to compare.'
    : `${products.length} products chosen`
}
