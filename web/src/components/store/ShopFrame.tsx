import type { ReactNode } from 'react'
import { CompareBar } from '@/components/product/CompareBar'
import { newsIfAny } from '@/lib/news-bar'
import { sellerIfAny } from '@/lib/seller'
import { categoriesIfAny } from '@/lib/shown-categories'
import { BottomBars } from './BottomBars'
import { NewsBar } from './NewsBar'
import { ShopFooter } from './ShopFooter'
import { ShopHeader } from './ShopHeader'

/**
 * Around every page for shoppers. It is the same for everyone, so it never reads a cookie. Its three answers are
 * asked for at once, and each is kept for all visitors.
 */
export async function ShopFrame({ children }: { children: ReactNode }) {
  const [categories, seller, news] = await Promise.all([
    categoriesIfAny(),
    sellerIfAny(),
    newsIfAny(),
  ])
  return (
    <div className="flex min-h-dvh flex-col">
      <a
        href="#content"
        className="sr-only focus:not-sr-only focus:m-2 focus:inline-flex focus:min-h-11 focus:items-center focus:self-start focus:px-4"
      >
        Skip to content
      </a>
      {news && <NewsBar sentence={news} />}
      <ShopHeader categories={categories} />
      <div id="content" className="grow">
        {children}
      </div>
      <BottomBars>
        <CompareBar />
      </BottomBars>
      <ShopFooter categories={categories} seller={seller} />
    </div>
  )
}
