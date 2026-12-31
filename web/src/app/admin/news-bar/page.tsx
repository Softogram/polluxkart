import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { NewsBar } from '@/components/store/NewsBar'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { NewsBarForm } from './NewsBarForm'

export const metadata: Metadata = {
  title: 'News bar',
  description: `The sentence above the header of every page of ${SHOP_NAME}, for news such as a holiday.`,
}

/** The one sentence above the header of every page for shoppers. Without a sentence there is no bar (#438). */
export default async function NewsBarPage() {
  let bar
  try {
    bar = await unwrap(serverApi.GET('/api/v1/admin/catalog/news-bar'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/news-bar" />
  }

  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">News bar</h1>
      <section aria-label="The bar now" className="space-y-4">
        <h2 className="text-lg font-semibold">The bar now</h2>
        {bar.sentence ? (
          <>
            <p>Every page for shoppers shows it above the header:</p>
            <NewsBar sentence={bar.sentence} />
          </>
        ) : (
          <p>There is no bar. Save a sentence, and every page for shoppers shows it.</p>
        )}
      </section>
      <section
        aria-label="Change the bar"
        className="space-y-4 rounded-lg border border-border p-4"
      >
        <h2 className="text-lg font-semibold">Change the bar</h2>
        <NewsBarForm bar={bar} />
      </section>
    </AdminFrame>
  )
}
