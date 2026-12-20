import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'

export default async function AccountPage() {
  let health
  try {
    health = await unwrap(serverApi.GET('/api/v1/health'))
  } catch (error) {
    return <PageFailed error={error} page="/account" />
  }

  return (
    <main>
      <h1>My account</h1>
      <p>This page is not built yet.</p>
      <p>The shop&apos;s API says: {health.status}</p>
    </main>
  )
}
