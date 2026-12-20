'use client'

import { useEffect } from 'react'
import { choose, type Category } from '@/lib/chosen-to-compare'

interface Props {
  category: Category | null
  products: string[]
}

/**
 * What stands side by side is what is ticked on all other pages. So somebody who takes one away here, or who
 * got the address from a friend, can go on choosing from there.
 */
export function KeepChoice({ category, products }: Props) {
  useEffect(() => choose(category, products), [category, products])
  return null
}
