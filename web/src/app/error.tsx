'use client'

import { useEffect } from 'react'
import { Failed } from '@/components/states/Failed'
import { ApiError } from '@/lib/api/errors'
import { GENERAL } from '@/lib/api/general'
import { reportInBrowser } from '@/lib/api/report-in-browser'

interface Props {
  error: unknown
  retry: () => void
}

/**
 * The last resort for a page that broke. Pages handle the failures they expect by themselves, and in the browser
 * Next.js hides what broke on the server, so this says the general sentence. It brings none of the sentences of
 * explain.ts, which each page would otherwise load once more for every page for errors above it (#162).
 */
export default function ErrorPage({ error, retry }: Props) {
  useEffect(() => reportInBrowser(error), [error])

  return (
    <main>
      <Failed reference={referenceOf(error)} onRetry={retry} isPage>
        {GENERAL}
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
