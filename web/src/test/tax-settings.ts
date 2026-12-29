import type { ShownSeller } from '@/lib/seller'
import type { TaxSettings } from '@/lib/tax-settings'

/** Nobody has typed in how shoppers reach the shop. */
const NO_CONTACT: TaxSettings['contact'] = {
  supportEmail: null,
  supportPhone: null,
  grievanceOfficerName: null,
  grievanceOfficerDesignation: null,
  version: 0,
}

/** How shoppers reach a made-up shop: the address and the number are nobody's. */
export const CONTACT: TaxSettings['contact'] = {
  supportEmail: 'care@example.com',
  supportPhone: '9876543210',
  grievanceOfficerName: 'Asha Example',
  grievanceOfficerDesignation: 'Proprietor',
  version: 4,
}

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
  contact: NO_CONTACT,
  shownOnPages: false,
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
  contact: NO_CONTACT,
  shownOnPages: false,
}

/** Everything, also what every page shows. */
export const EVERYTHING: TaxSettings = { ...COMPLETE, contact: CONTACT, shownOnPages: true }

/** What the footer of every page shows of that shop. */
export const SELLER: ShownSeller = {
  legalName: 'Sample Traders',
  gstin: '09AAAAA0000A1Z0',
  address: {
    line1: '1 Example Road',
    line2: 'Sample Market',
    city: 'Sample Town',
    pincode: '226001',
    state: 'UTTAR_PRADESH',
  },
  customerCare: { email: 'care@example.com', phone: '9876543210' },
  grievanceOfficer: {
    name: 'Asha Example',
    designation: 'Proprietor',
    email: 'care@example.com',
    phone: '9876543210',
  },
}
