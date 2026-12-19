'use client'

import { Failed } from '@/components/states/Failed'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'

interface Props {
  error: unknown
  retry: () => void
}

/** The last resort for a page that broke. Pages handle the failures they expect by themselves. */
export default function ErrorPage({ error, retry }: Props) {
  return (
    <main>
      <Failed reference={referenceOf(error)} onRetry={retry} isPage>
        {explain(error)}
      </Failed>
    </main>
  )
}

/** Next.js hides an error of the server from the browser, and gives a number that its log has too. */
function referenceOf(error: unknown): string | null {
  if (error instanceof ApiError) return error.requestId
  const { digest } = error as { digest?: string }
  return digest ?? null
}
