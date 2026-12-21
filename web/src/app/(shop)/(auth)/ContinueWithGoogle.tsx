import Image from 'next/image'
import { buttonStyle } from '@/components/ui/Button'
import { googleSignInAddress } from '@/lib/api/google'
import { AgreeToTerms } from './AgreeToTerms'
import google from './google.png'

/**
 * Leads to Google and from there to the given page. Somebody who comes back for the first time gets an
 * account, so the pages for signing in and for a new account both show it, with the sentence that says
 * what continuing means.
 */
export function ContinueWithGoogle({ next }: { next: string }) {
  return (
    <>
      {/* Not a Link, because the API answers here and not a page of ours. */}
      <a href={googleSignInAddress(next)} className={`w-full ${buttonStyle({ kind: 'outline' })}`}>
        {/* Google's own picture, which nobody may change. So Next.js sends it as it is. */}
        <Image src={google} alt="" width={20} height={20} unoptimized className="rounded-full" />
        Continue with Google
      </a>
      <AgreeToTerms by="continuing with Google" />
      <p className="flex items-center gap-4 text-sm text-muted-foreground before:h-px before:flex-1 before:bg-border after:h-px after:flex-1 after:bg-border">
        or
      </p>
    </>
  )
}
