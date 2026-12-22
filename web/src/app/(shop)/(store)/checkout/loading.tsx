import { Skeleton } from '@/components/states/States'
import { Waiting } from './Waiting'

/** While the address book is on its way. */
export default function LoadingCheckout() {
  return (
    <main className="mx-auto max-w-5xl space-y-6 px-4 py-8">
      <Skeleton size="h-8 w-40" />
      <Waiting />
    </main>
  )
}
