import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'

/** While the invoices are on their way, boxes as large as the list, so that nothing jumps. */
export default function LoadingInvoices() {
  return (
    <AdminFrame>
      <PageTitle
        title="Invoices"
        line="Each shipped order has one GST invoice. Nobody can change or delete one."
      />
      <Loading what="Loading the invoices">
        <div className="space-y-4">
          <Skeleton size="h-28 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-24 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
