import type { Metadata } from 'next'

/**
 * What apps such as WhatsApp show beside a link to any page of ours. A page with a picture of its own adds it to
 * this, because Next.js takes either all of this or all of what the page says.
 */
export const PREVIEW = {
  siteName: 'PolluxKart',
  locale: 'en_IN',
  type: 'website',
} satisfies Metadata['openGraph']
