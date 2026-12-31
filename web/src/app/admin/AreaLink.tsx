'use client'

import type { Route } from 'next'
import Link from 'next/link'
import { usePathname } from 'next/navigation'
import type { ReactNode } from 'react'
import { placeOf } from './areas'

/**
 * One row of the admin's menu (#424). The open area stands out, and says so to a screen reader: its own page, or a
 * page inside it, such as one order in the orders. A row with a number that waits is named with it, as "Orders, 3 to
 * pack".
 */
export function AreaLink(props: { href: Route; label?: string; children: ReactNode }) {
  const { href, label, children } = props
  const place = placeOf({ href }, usePathname())
  return (
    <Link
      href={href}
      aria-label={label}
      aria-current={place === 'page' ? 'page' : place === 'inside' ? 'true' : undefined}
      className={`flex min-h-11 items-center gap-3 rounded-md px-3 text-sm text-foreground ${place ? 'bg-background font-semibold shadow-sm' : 'font-medium hover:bg-background'}`}
    >
      {children}
    </Link>
  )
}
