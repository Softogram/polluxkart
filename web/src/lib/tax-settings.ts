import type { components } from './api/schema'

/** What a GST invoice prints about the shop. Everything but the state is null until an admin has typed it in. */
export type TaxSettings = components['schemas']['TaxSettingsView']
export type Signature = TaxSettings['signature']

/** What an invoice still needs, in words, or null when it can print all that it must. */
export function missingIn({ complete, legalName, signature }: TaxSettings): string | null {
  if (complete) return null
  const missing = [
    ...(legalName == null ? ['the details'] : []),
    ...(signature.sha256 == null ? ['the signature'] : []),
  ]
  return missing.join(' and ')
}
