import Image from 'next/image'
import { buttonStyle } from '@/components/ui/Button'
import { googleSignInAddress } from '@/lib/api/google'
import google from './google.png'

/** Leads to Google, and from there to the given page of ours. The words are among those that Google allows. */
export function GoogleLink({ next, children }: { next: string; children: string }) {
  return (
    // Not a Link, because the API answers here and not a page of ours.
    <a href={googleSignInAddress(next)} className={`w-full ${buttonStyle({ kind: 'outline' })}`}>
      {/* Google's own picture, which nobody may change. So Next.js sends it as it is. */}
      <Image src={google} alt="" width={20} height={20} unoptimized className="rounded-full" />
      {children}
    </a>
  )
}
