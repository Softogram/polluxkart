import { Skeleton } from '@/components/states/States'
import { PAGE_WIDTH } from '@/components/ui/page-width'
import { Waiting } from './Waiting'

/** While the address book is on its way. */
export default function LoadingCheckout() {
  return (
    <main className={`${PAGE_WIDTH} space-y-6 py-8`}>
      <Skeleton size="h-8 w-40" />
      <Waiting />
    </main>
  )
}
