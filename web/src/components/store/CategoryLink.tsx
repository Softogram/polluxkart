import Link from 'next/link'
import type { ReactNode } from 'react'

interface Props {
  category: { name: string }
  className?: string
  children?: ReactNode
}

/**
 * Leads to what the shop sells in a category. The search knows the names of the categories, so it shows one
 * until they have pages of their own (#112).
 *
 * Not loaded before somebody presses it: they stand on every page, and there can be many.
 */
export function CategoryLink({ category: { name }, className, children = name }: Props) {
  return (
    <Link
      href={`/search?${new URLSearchParams({ q: name })}`}
      prefetch={false}
      className={className}
    >
      {children}
    </Link>
  )
}
