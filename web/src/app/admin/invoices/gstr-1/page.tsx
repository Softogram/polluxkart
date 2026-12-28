import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { todayInIndia } from '@/lib/coupons'
import { periodsUntil } from '@/lib/gstr1'
import { AdminFrame } from '../../AdminFrame'
import { ExportForm } from './ExportForm'

export const metadata: Metadata = {
  title: 'Numbers for your accountant',
  description:
    'Download what the shop sold in a month or a quarter, for the GST return GSTR-1 that your accountant files.',
}

/** The numbers of a month or a quarter for the GST return GSTR-1 (#158). */
export default async function Gstr1Page() {
  try {
    // The page shows nothing of the shop, but nobody except an admin may see it.
    await unwrap(serverApi.GET('/api/v1/admin/invoices', { params: { query: { size: 1 } } }))
  } catch (error) {
    return <PageFailed error={error} page="/admin/invoices/gstr-1" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Numbers for your accountant</h1>
      <div className="max-w-2xl space-y-3 text-sm">
        <p>
          Your accountant tells the tax office what the shop sold, in a GST return called GSTR-1.
          This file has the numbers for it, from every invoice and credit note of a month or a
          quarter.
        </p>
        <p>
          It is a ZIP, which is several files packed into one. Send it to your accountant as it is.
          It holds no names or addresses of shoppers.
        </p>
        <p>
          Downloading it sends nothing to the tax office. The history of changes keeps who
          downloaded which month or quarter.
        </p>
      </div>
      <ExportForm {...periodsUntil(todayInIndia())} />
      <p className="text-sm text-muted-foreground">
        While a month or a quarter is not over yet, more invoices and credit notes can follow.
        Download it again when it is over.
      </p>
      <p className="text-sm">
        <TextLink href="/admin/invoices">Back to the invoices</TextLink>
      </p>
    </AdminFrame>
  )
}
