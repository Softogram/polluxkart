import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'

export default async function AccountPage() {
  const health = await unwrap(serverApi.GET('/api/v1/health'))
  return (
    <main>
      <h1>My account</h1>
      <p>This page is not built yet.</p>
      <p>The shop&apos;s API says: {health.status}</p>
    </main>
  )
}
