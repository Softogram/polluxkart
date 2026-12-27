import { GoogleLink } from '@/components/GoogleLink'
import { AgreeToTerms } from './AgreeToTerms'

/**
 * Leads to Google and from there to the given page. Somebody who comes back for the first time gets an
 * account, so the pages for signing in and for a new account both show it, with the sentence that says
 * what continuing means.
 */
export function ContinueWithGoogle({ next }: { next: string }) {
  return (
    <>
      <GoogleLink next={next}>Continue with Google</GoogleLink>
      <AgreeToTerms by="continuing with Google" />
      <p className="flex items-center gap-4 text-sm text-muted-foreground before:h-px before:flex-1 before:bg-border after:h-px after:flex-1 after:bg-border">
        or
      </p>
    </>
  )
}
