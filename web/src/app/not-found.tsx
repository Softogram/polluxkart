import { SearchX } from 'lucide-react'
import type { Metadata } from 'next'
import { Empty } from '@/components/states/States'

export const metadata: Metadata = { title: 'Page not found' }

/** Also for pages that call notFound(). The search box and the categories join with E09. */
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
    </main>
  )
}
