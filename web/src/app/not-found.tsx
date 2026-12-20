import type { Metadata } from 'next'
import { MissingPage } from '@/components/store/MissingPage'
import { ShopFrame } from '@/components/store/ShopFrame'

export const metadata: Metadata = { title: 'Page not found' }

/** For an address without a page. Nothing is around it, so it brings the header and the footer itself. */
export default function NotFoundPage() {
  return (
    <ShopFrame>
      <MissingPage />
    </ShopFrame>
  )
}
