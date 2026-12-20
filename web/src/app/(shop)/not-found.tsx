import type { Metadata } from 'next'
import { MissingPage } from '@/components/store/MissingPage'

export const metadata: Metadata = { title: 'Page not found' }

/** For a page that calls notFound(), such as one for a product that is gone. The frame is already there. */
export default function NotFoundInTheShop() {
  return <MissingPage />
}
