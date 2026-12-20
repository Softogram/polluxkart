import { notFound, redirect } from 'next/navigation'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { codeAddress, signInAddress } from '@/lib/sign-in'
import { Failed } from './Failed'

/**
 * For a page of one visitor whose data did not come: try { ... } catch (error) { return
 * <PageFailed error={error} page="/account" /> }. Not for a page that is kept for everyone: let
 * that one throw, so that Next.js goes on showing the last good copy.
 */
export function PageFailed({ error, page }: { error: unknown; page: string }) {
  if (!(error instanceof ApiError)) throw error
  if (error.code === 'unauthenticated') redirect(signInAddress(page))
  if (error.code === 'totp_required') redirect(codeAddress(page))
  // What is not for this visitor does not exist for them. And a page sends nothing but what stands in
  // its address, so when that is not valid, the address is wrong.
  if (error.status === 404 || error.code === 'forbidden' || error.code === 'validation_failed')
    notFound()

  // Nobody else writes it down, because the page itself does not fail.
  if (error.status === 0 || error.status >= 500) console.error(error)
  return (
    <main>
      <Failed reference={error.requestId} isPage>
        {explain(error)}
      </Failed>
    </main>
  )
}
