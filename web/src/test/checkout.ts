import type { Address } from '@/lib/address'
import type { PlacedOrder, Quote, QuoteLine } from '@/lib/checkout'

/** Made up, like everything here. */
export const HOME: Address = {
  id: 'a-home',
  name: 'Priya Sharma',
  phone: '9876543210',
  line1: 'Flat 4B, Lotus Apartments',
  line2: 'Hazratganj',
  landmark: null,
  city: 'Lucknow',
  state: 'UTTAR_PRADESH',
  pincode: '226001',
}

export const OFFICE: Address = {
  ...HOME,
  id: 'a-office',
  name: 'Priya at work',
  line1: '12 MG Road',
  line2: null,
  city: 'Bengaluru',
  state: 'KARNATAKA',
  pincode: '560001',
}

export const PHONE = {
  sku: 'v-black',
  slug: 'samsung-galaxy-a56',
  name: 'Galaxy A56',
  brand: 'Samsung',
  choices: 'Black, 128 GB',
  options: { colour: 'Black', storage: '128 GB' },
  picture: {
    files: [{ address: 'https://media.polluxkart.com/a-320.jpg', width: 320, height: 240 }],
    alt: 'Galaxy A56 from the front',
  },
  quantity: 2,
  stock: 'IN_STOCK',
  unitPricePaise: 2999900,
  mrpPaise: 3499900,
  amountPaise: 5999800,
  discountPaise: 0,
  taxablePaise: 5084576,
  gstRateBps: 1800,
  hsnCode: '8517',
  cgstPaise: 457612,
  sgstPaise: 457612,
  igstPaise: 0,
} satisfies QuoteLine

export const CASE = {
  ...PHONE,
  sku: 'v-case',
  slug: 'spigen-clear-case',
  name: 'Clear Case',
  brand: 'Spigen',
  choices: '',
  options: {},
  picture: null,
  quantity: 1,
  unitPricePaise: 99900,
  mrpPaise: 99900,
  amountPaise: 99900,
  taxablePaise: 84661,
  cgstPaise: 7620,
  sgstPaise: 7619,
} satisfies QuoteLine

/** Of a product that is not sold any more: no price, and no tax. */
export const GONE = {
  ...CASE,
  sku: 'v-gone',
  slug: 'samsung-galaxy-a17',
  name: 'Galaxy A17',
  stock: 'NOT_ON_SALE',
  unitPricePaise: null,
  mrpPaise: null,
  amountPaise: null,
  discountPaise: null,
  taxablePaise: null,
  gstRateBps: null,
  hsnCode: null,
  cgstPaise: null,
  sgstPaise: null,
  igstPaise: null,
} satisfies QuoteLine

/**
 * To Lucknow, inside the shop's state. The sums are made up, and on purpose not those of the lines, so a page that
 * adds itself is seen.
 */
export const QUOTE = {
  lines: [PHONE, CASE],
  units: 3,
  goodsPaise: 6099700,
  discountPaise: 0,
  delivery: {
    feePaise: 0,
    taxablePaise: 0,
    cgstPaise: 0,
    sgstPaise: 0,
    igstPaise: 0,
    freeFromPaise: null,
    outcome: 'IN_DAYS',
    district: 'Lucknow',
    state: 'UTTAR_PRADESH',
    fewestDays: 2,
    mostDays: 4,
  },
  totalPaise: 6111100,
  taxablePaise: 5169237,
  cgstPaise: 465232,
  sgstPaise: 465231,
  igstPaise: 0,
  placeOfSupply: 'UTTAR_PRADESH',
  supply: 'WITHIN_STATE',
  paymentMethod: 'ONLINE',
  cash: {
    refusals: ['CASH_NOT_OFFERED'],
    feePaise: 0,
    mostTotalPaise: 5000000,
    openOrdersMost: 2,
    openOrders: 0,
  },
  problems: [],
} satisfies Quote

/** QUOTE where the area offers cash, as a new shop has the rule of cash: up to ₹50,000, 2 orders at once, no fee. */
export const WITH_CASH = {
  ...QUOTE,
  cash: { ...QUOTE.cash, refusals: [] },
} satisfies Quote

/** To Bengaluru, in another state: all the GST is IGST. */
export const TO_BENGALURU = {
  ...QUOTE,
  delivery: {
    ...QUOTE.delivery,
    district: 'Bengaluru',
    state: 'KARNATAKA',
    fewestDays: 4,
    mostDays: 6,
  },
  totalPaise: 6122200,
  cgstPaise: 0,
  sgstPaise: 0,
  igstPaise: 930463,
  placeOfSupply: 'KARNATAKA',
  supply: 'BETWEEN_STATES',
} satisfies Quote

/** The order of QUOTE, placed and waiting for its payment. */
export const PLACED = {
  number: 'PK2612-00042',
  status: 'PENDING_PAYMENT',
  paymentMethod: 'ONLINE',
  totalPaise: 6111100,
  placedAt: '2026-12-22T09:30:00Z',
} satisfies PlacedOrder
