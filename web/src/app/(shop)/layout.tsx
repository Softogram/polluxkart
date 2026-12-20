import type { ReactNode } from 'react'
import { ShopFrame } from '@/components/store/ShopFrame'

export default function ShopLayout({ children }: { children: ReactNode }) {
  return <ShopFrame>{children}</ShopFrame>
}
