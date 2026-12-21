import { TextLink } from '@/components/ui/TextLink'
import { PRIVACY, TERMS } from '@/lib/legal'

/**
 * "our Terms and conditions and our Privacy policy", with a link to each. Few people open them, so the browser
 * does not load them before a click. Until #170 writes them they answer "not found", and loading them ahead
 * would put that into the console of every page that shows this sentence.
 */
export function TermsAndPrivacy() {
  return (
    <>
      our{' '}
      <TextLink href={TERMS} prefetch={false}>
        Terms and conditions
      </TextLink>{' '}
      and our{' '}
      <TextLink href={PRIVACY} prefetch={false}>
        Privacy policy
      </TextLink>
    </>
  )
}
