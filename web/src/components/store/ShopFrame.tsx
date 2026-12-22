import type { ReactNode } from 'react'
import { CompareBar } from '@/components/product/CompareBar'
import { categoriesIfAny } from '@/lib/shown-categories'
import { BottomBars } from './BottomBars'
import { ShopFooter } from './ShopFooter'
import { ShopHeader } from './ShopHeader'

/** Around every page for shoppers. It is the same for everyone, so it never reads a cookie. */
export async function ShopFrame({ children }: { children: ReactNode }) {
  const categories = await categoriesIfAny()
  return (
    <div className="flex min-h-dvh flex-col">
      <a
        href="#content"
        className="sr-only focus:not-sr-only focus:m-2 focus:inline-flex focus:min-h-11 focus:items-center focus:self-start focus:px-4"
      >
        Skip to content
      </a>
      <ShopHeader categories={categories} />
      <div id="content" className="grow">
        {children}
      </div>
      <BottomBars>
        <CompareBar />
      </BottomBars>
      <ShopFooter categories={categories} />
    </div>
  )
}
