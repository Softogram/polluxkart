import { SearchX } from 'lucide-react'
import { Empty } from '@/components/states/States'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { categoriesIfAny } from '@/lib/shown-categories'
import { WhatWeSell } from './CategoryButtons'

/** What stands between the header and the footer when there is nothing to show. */
export async function MissingPage() {
  return (
    <main>
      <Empty
        icon={SearchX}
        title="We could not find this page"
        next={{ href: '/', text: 'Go to the shop' }}
        isPage
      >
        The address may be wrong, or the page is gone. You can search for a product at the top.
      </Empty>
      <div className={PAGE_WIDTH}>
        <WhatWeSell categories={await categoriesIfAny()} />
      </div>
    </main>
  )
}
