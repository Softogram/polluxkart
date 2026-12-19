import { catalogApi } from '@/lib/api/catalog'
import { unwrap } from '@/lib/api/errors'

export default async function HomePage() {
  const health = await unwrap(catalogApi('home').GET('/api/v1/health'))

  return (
    <main>
      <h1>PolluxKart</h1>
      <p>This page is not built yet.</p>
      <p>The shop&apos;s API said: {health.status}</p>
    </main>
  )
}
