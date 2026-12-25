import type { TaxSettings } from '@/lib/tax-settings'

/** As a new shop has them: the state alone. */
export const NOTHING_YET: TaxSettings = {
  state: 'UTTAR_PRADESH',
  legalName: null,
  gstin: null,
  addressLine1: null,
  addressLine2: null,
  city: null,
  pincode: null,
  invoicePrefix: null,
  version: 0,
  signature: { sha256: null, version: 0 },
  complete: false,
}

/** Everything that an invoice needs. The shop and its number are made up. */
export const COMPLETE: TaxSettings = {
  state: 'UTTAR_PRADESH',
  legalName: 'Sample Traders',
  gstin: '09AAAAA0000A1Z0',
  addressLine1: '1 Example Road',
  addressLine2: 'Sample Market',
  city: 'Sample Town',
  pincode: '226001',
  invoicePrefix: 'PK',
  version: 3,
  signature: { sha256: 'ab12cd34'.repeat(8), version: 2 },
  complete: true,
}
