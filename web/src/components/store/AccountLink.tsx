'use client'

import { UserRound } from 'lucide-react'
import Link from 'next/link'
import { usePathname, useSearchParams } from 'next/navigation'
import { useEffect } from 'react'
import { buttonStyle } from '@/components/ui/Button'
import { signInAddress } from '@/lib/sign-in'
import { askWhoIsHere, useVisitor } from '@/lib/visitor'

/**
 * Says who is signed in. Until that is known, and without JavaScript, it says "Account", which is right for
 * everybody: that page leads a stranger to the sign-in page.
 */
export function AccountLink() {
  const visitor = useVisitor()
  const [page, query] = [usePathname(), useSearchParams().toString()]

  useEffect(() => {
    void askWhoIsHere()
    // The back button can bring a page back as it was before somebody signed out.
    const returned = ({ persisted }: PageTransitionEvent) => {
      if (persisted) void askWhoIsHere()
    }
    window.addEventListener('pageshow', returned)
    return () => window.removeEventListener('pageshow', returned)
  }, [])

  const name = visitor?.name ?? null
  const isStranger = visitor?.signedIn === false
  return (
    <Link
      href={isStranger ? signInAddress(query ? `${page}?${query}` : page) : '/account'}
      prefetch={false}
      aria-label={name === null ? undefined : `Account of ${name}`}
      className={buttonStyle({ kind: 'ghost' })}
    >
      <UserRound aria-hidden />
      <span className="sr-only sm:not-sr-only">
        <span className="block max-w-24 truncate">
          {isStranger ? 'Sign in' : (name ?? 'Account')}
        </span>
      </span>
    </Link>
  )
}
