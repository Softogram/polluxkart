import Link from 'next/link'
import type { ReactNode } from 'react'
import { pageOf } from '@/lib/api/product-list'

interface Props {
  category: { slug: string; name: string }
  className?: string
  children?: ReactNode
}

/**
 * Leads to the page of a category. Not loaded before somebody presses it: they stand on every page, and there
 * can be many.
 */
export function CategoryLink({ category: { slug, name }, className, children = name }: Props) {
  return (
    <Link href={pageOf({ category: slug })} prefetch={false} className={className}>
      {children}
    </Link>
  )
}
