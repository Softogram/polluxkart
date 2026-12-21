import { TermsAndPrivacy } from '@/components/TermsAndPrivacy'

/**
 * The sentence above a button that makes an account. Pressing the button is the agreement, which the shop
 * records with the version of the texts and the time (#168).
 */
export function AgreeToTerms({ by }: { by: 'creating an account' | 'continuing with Google' }) {
  return (
    <p className="text-sm">
      By {by}, you agree to <TermsAndPrivacy />.
    </p>
  )
}
