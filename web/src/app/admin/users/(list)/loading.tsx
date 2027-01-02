import { Loading, Skeleton } from '@/components/states/States'
import { AdminFrame } from '../../AdminFrame'
import { PageTitle } from '../../PageTitle'

/** While the accounts are on their way, boxes as large as the list, so that nothing jumps. */
export default function LoadingAccounts() {
  return (
    <AdminFrame>
      <PageTitle
        title="Accounts"
        line="Find somebody who needs help: their email address or name is enough."
      />
      <Loading what="Loading the accounts">
        <div className="space-y-4">
          <Skeleton size="h-20 w-full" />
          {[1, 2, 3, 4, 5].map((row) => (
            <Skeleton key={row} size="h-14 w-full" />
          ))}
        </div>
      </Loading>
    </AdminFrame>
  )
}
