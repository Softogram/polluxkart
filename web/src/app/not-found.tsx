import { SearchX } from 'lucide-react'
import type { Metadata } from 'next'
import { Empty } from '@/components/states/States'
import { SearchBox } from '@/components/store/SearchBox'

export const metadata: Metadata = { title: 'Page not found' }

/** Also for pages that call notFound(). The search box moves to the header with #118. */
export default function NotFoundPage() {
  return (
    <main>
      <Empty
        icon={SearchX}
        title="We could not find this page"
        next={{ href: '/', text: 'Go to the shop' }}
        isPage
      >
        The address may be wrong, or the page is gone.
      </Empty>
      <div className="mx-auto max-w-xl px-4 pb-16">
        <SearchBox />
      </div>
    </main>
  )
}
