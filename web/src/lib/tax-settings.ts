import type { components } from './api/schema'

/** What a GST invoice prints about the shop. Everything but the state is null until an admin has typed it in. */
export type TaxSettings = components['schemas']['TaxSettingsView']
export type Signature = TaxSettings['signature']
/** How shoppers reach customer care and the grievance officer. All four fields are null until typed in. */
export type Contact = TaxSettings['contact']

/** What an invoice still needs, in words, or null when it can print all that it must. */
export function missingIn({ complete, legalName, signature }: TaxSettings): string | null {
  if (complete) return null
  const missing = [
    ...(legalName == null ? ['the details'] : []),
    ...(signature.sha256 == null ? ['the signature'] : []),
  ]
  return missing.join(' and ')
}

/**
 * What the pages of the shop still need to say who sells, in words, or null when every page shows it. They need no
 * signature.
 */
export function missingOnPages({ shownOnPages, legalName, contact }: TaxSettings): string | null {
  if (shownOnPages) return null
  const missing = [
    ...(legalName == null ? ['the details'] : []),
    ...(contact.supportEmail == null ? ['customer care and the grievance officer'] : []),
  ]
  return missing.join(' and ')
}
