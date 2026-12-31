import { Suspense, type ReactNode } from 'react'
import { AdminMenu } from './AdminMenu'
import { accountIfAny } from './counts'
import { ReviewsToCheck, ToPack } from './MenuCounts'

/**
 * The frame around every admin page (#424), which stays when an admin moves from one page to another. Only an admin
 * sees it: for anybody else the page stands alone, and answers "not found" or leads to signing in, as before. A page
 * that is not found shows the shop's page "not found" in place of the whole frame, because Next.js puts that page
 * around this layout. The numbers of the menu come on their own, so that a slow count never holds a page back.
 */
export default async function AdminLayout({ children }: { children: ReactNode }) {
  const account = await accountIfAny()
  if (account?.role !== 'ADMIN') return children
  return (
    <AdminMenu
      email={account.email}
      counts={{
        orders: (
          <Suspense fallback={null}>
            <ToPack />
          </Suspense>
        ),
        bag: (
          <Suspense fallback={null}>
            <ToPack onTheBag />
          </Suspense>
        ),
        reviews: (
          <Suspense fallback={null}>
            <ReviewsToCheck />
          </Suspense>
        ),
      }}
    >
      {children}
    </AdminMenu>
  )
}
