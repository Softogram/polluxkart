import type { Metadata } from 'next'
import { SHOP_NAME } from '@/lib/shop'

export const metadata: Metadata = {
  title: 'About us',
  description: `Who runs ${SHOP_NAME}, an electronics shop of a family business in India.`,
}

export default function AboutPage() {
  return (
    <main>
      <h1>About {SHOP_NAME}</h1>
      <p>This page is not built yet.</p>
    </main>
  )
}
