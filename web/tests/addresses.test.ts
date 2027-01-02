import { execFileSync, spawn, type ChildProcess } from 'node:child_process'
import { once } from 'node:events'
import { globSync, readFileSync } from 'node:fs'
import { createServer, type IncomingHttpHeaders, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { text } from 'node:stream/consumers'
import { gzipSync } from 'node:zlib'
import { afterAll, beforeAll, describe, expect, it, onTestFinished } from 'vitest'
import type { ErrorReport } from '@/lib/api/error-report'
import { LOGO_FOR_RAZORPAY } from '@/lib/logo-for-razorpay'
import { SHOP_ADDRESS, SHOP_NAME } from '@/lib/shop'
import { readPng } from '@/test/png'

const NEXT = 'node_modules/next/dist/bin/next'
const SECRET = 'a-secret-that-only-this-test-knows'
const env = {
  ...process.env,
  NEXT_TELEMETRY_DISABLED: '1',
  REVALIDATE_SECRET: SECRET,
  SITE_PUBLIC_URL: SHOP_ADDRESS,
  MEDIA_ADDRESS: 'https://media.shop.test',
  RAZORPAY_CHECKOUT: 'https://checkout.razorpay.com/v1/checkout.js',
}

const PHONES = {
  id: '1',
  version: 0,
  slug: 'phones',
  name: 'Phones',
  parent: null,
  hsnCode: null,
  gstRateBps: null,
}
const COLOUR = {
  id: '1',
  version: 0,
  key: 'colour',
  kind: 'CHOICE',
  label: 'Colour',
  group: 'Body',
  unit: null,
  choices: ['Black'],
  filterable: true,
  comparable: true,
  variant: true,
}

/** The one area that a new shop has. */
const EVERYWHERE_ELSE = {
  id: '1',
  name: 'Everywhere else',
  everywhereElse: true,
  rule: 'NOT_DECIDED',
  fewestDays: null,
  mostDays: null,
  cashOnDelivery: false,
  version: 0,
  covers: { states: 0, districts: 0, pincodes: 0, circles: 0 },
  answersFor: 0,
  coveredAbove: 0,
}

const LIST = {
  items: [
    {
      id: '0190a1b2-0000-7000-8000-00000000a560',
      slug: 'samsung-galaxy-a56',
      name: 'Galaxy A56',
      brand: 'Samsung',
      category: { slug: 'phones', name: 'Phones' },
      countryOfOrigin: 'IN',
      picture: {
        files: [{ address: 'https://media.shop.test/a-320.jpg', width: 320, height: 240 }],
        alt: 'Galaxy A56 from the front',
      },
      pricePaise: 2999900,
      severalPrices: false,
      mrpPaise: 3499900,
      discountPercent: 14,
    },
  ],
  page: 1,
  size: 24,
  totalItems: 1,
  totalPages: 1,
  filters: { price: null, brands: [], categories: [], countries: [], specs: [] },
}

const GALAXY = {
  id: '0190a1b2-0000-7000-8000-00000000a560',
  slug: 'samsung-galaxy-a56',
  name: 'Galaxy A56',
  brand: { slug: 'samsung', name: 'Samsung' },
  categories: [{ slug: 'phones', name: 'Phones' }],
  modelNumber: null,
  description: 'Bright.',
  warrantyMonths: 12,
  pieces: 1,
  countryOfOrigin: 'IN',
  maker: 'Acme',
  options: [{ key: 'colour', label: 'Colour', values: ['Black', 'Blue'] }],
  versions: [
    {
      id: 'v-black',
      options: { colour: 'Black' },
      pricePaise: 2999900,
      mrpPaise: 3499900,
      discountPercent: 14,
    },
    {
      id: 'v-blue',
      options: { colour: 'Blue' },
      pricePaise: 3099900,
      mrpPaise: 3499900,
      discountPercent: 11,
    },
  ],
  pictures: [
    {
      files: [{ address: 'https://media.shop.test/a-320.jpg', width: 320, height: 240 }],
      preview: {
        address: 'https://media.shop.test/a-preview.jpg',
        width: 1200,
        height: 630,
      },
      alt: 'Galaxy A56 from the front',
      key: null,
      value: null,
    },
  ],
  specifications: [{ group: 'General', label: '5G', kind: 'YES_NO', unit: null, value: 'true' }],
}

const COMPARISON = {
  products: ['Galaxy A56', 'Galaxy A17'].map((name) => ({ ...LIST.items[0], name, slug: name })),
  specifications: [
    { group: 'General', label: '5G', kind: 'YES_NO', unit: null, values: [['true'], []] },
  ],
}

const SWIFT = {
  id: '1',
  version: 0,
  name: 'Swift Parcels',
  trackingPage: 'https://courier.example/track/{number}',
  status: 'OFFERED',
}

const DIWALI = {
  id: '1',
  version: 0,
  code: 'DIWALI10',
  kind: 'PERCENT',
  percent: 10,
  amountPaise: null,
  minimumOrderPaise: null,
  maximumDiscountPaise: 50000,
  startsOn: '2026-12-01',
  endsOn: '2026-12-31',
  totalLimit: 100,
  perShopperLimit: 1,
  uses: 3,
  status: 'ACTIVE',
  standing: 'RUNNING',
  createdAt: '2026-11-30T10:00:00Z',
}

/** A review of Galaxy A56 that waits for an admin (#161). */
const WAITING_REVIEW = {
  id: '1',
  productId: '1',
  product: { id: '1', name: 'Galaxy A56', brand: 'Samsung', slug: 'samsung-galaxy-a56' },
  version: 'Black, 128 GB',
  rating: 1,
  title: 'Stopped charging',
  text: 'It stopped charging after a week.',
  shownAs: 'Asha',
  status: 'PENDING',
  rejectionReason: null,
  revision: 1,
  writtenAt: '2026-12-26T10:00:00Z',
  changedAt: '2026-12-26T10:00:00Z',
  publishedAt: null,
  decidedAt: null,
  decidedBy: null,
}

const ANSWERS: Record<string, object> = {
  '/api/v1/categories': {
    items: [{ slug: 'phones', name: 'Phones', icon: null, picture: null, products: 1, inside: [] }],
  },
  // Who sells, in the footer of every page (#171). The shop and its number are made up.
  '/api/v1/seller': {
    seller: {
      legalName: 'Sample Traders',
      gstin: '09AAAAA0000A1Z0',
      address: {
        line1: '1 Example Road',
        line2: null,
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
    },
  },
  // The sentence above the header of every page (#438).
  '/api/v1/news-bar': { sentence: 'No deliveries on 26 January.' },
  '/api/v1/products?size=12': LIST,
  '/api/v1/products/samsung-galaxy-a56': GALAXY,
  // Not what the API promises, so our own code breaks on it.
  '/api/v1/products/without-versions': { ...GALAXY, versions: null },
  '/api/v1/search?q=galaxy&page=1': { correctedTo: null, list: LIST },
  '/api/v1/compare?product=a56&product=a17': COMPARISON,
  '/api/v1/product-addresses': { items: ['samsung-galaxy-a56'], nextCursor: 'samsung-galaxy-a56' },
  '/api/v1/product-addresses?cursor=samsung-galaxy-a56': {
    items: ['zorvex-pocket'],
    nextCursor: null,
  },
  '/api/v1/brands': { items: [{ slug: 'samsung', name: 'Samsung' }] },
  '/api/v1/brands/samsung/products?page=1': LIST,
  '/api/v1/categories/phones/products?page=1': LIST,
  '/api/v1/categories/phones/products?brand=samsung&page=1': LIST,
  '/api/v1/categories/phones/products?page=2': { ...LIST, items: [], page: 2 },
  '/api/v1/admin/catalog/products?page=1': {
    items: [
      {
        id: '1',
        name: 'Galaxy A56',
        status: 'PUBLISHED',
        category: 'Phones',
        brand: 'boAt',
        versions: 1,
        lowestPricePaise: 2999900,
      },
    ],
    page: 1,
    size: 50,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/admin/catalog/products/1': {
    id: '1',
    slug: 'boat-galaxy-a56',
    status: 'PUBLISHED',
    version: 1,
    wasShown: true,
    missing: [],
    name: 'Galaxy A56',
    category: '1',
    brand: '1',
    modelNumber: null,
    description: 'Bright.',
    warrantyMonths: 12,
    hsnCode: '8517',
    gstRateBps: 1800,
    countryOfOrigin: 'IN',
    maker: 'Acme',
    pieces: 1,
    specifications: [],
    skus: [
      {
        id: '1',
        code: 'A56',
        mrpPaise: 3499900,
        pricePaise: 2999900,
        weightGrams: null,
        active: true,
        options: {},
      },
    ],
    pictures: [
      {
        picture: '1',
        files: [{ address: 'https://media.shop.test/a-320.jpg', width: 320, height: 240 }],
        alt: 'Galaxy A56 from the front',
        field: null,
        value: null,
      },
    ],
  },
  '/api/v1/admin/inventory/stock?sku=1': {
    items: [{ sku: '1', onHand: 10, reserved: 2, available: 8 }],
  },
  '/api/v1/admin/inventory/low-stock-limit': { units: 3, version: 0 },
  '/api/v1/admin/catalog/news-bar': { sentence: 'No deliveries on 26 January.', version: 1 },
  '/api/v1/admin/checkout/delivery-fee': { feePaise: 4900, freeFromPaise: 50000, version: 2 },
  '/api/v1/admin/checkout/cash-on-delivery': {
    mostTotalPaise: 5000000,
    openOrdersMost: 2,
    feePaise: 0,
    version: 0,
  },
  '/api/v1/admin/invoices/settings': {
    state: 'UTTAR_PRADESH',
    legalName: 'Sample Traders',
    gstin: '09AAAAA0000A1Z0',
    addressLine1: '1 Example Road',
    addressLine2: null,
    city: 'Sample Town',
    pincode: '226001',
    invoicePrefix: 'PK',
    version: 1,
    signature: { sha256: null, version: 0 },
    complete: false,
    contact: {
      supportEmail: null,
      supportPhone: null,
      grievanceOfficerName: null,
      grievanceOfficerDesignation: null,
      version: 0,
    },
    shownOnPages: false,
  },
  '/api/v1/admin/users?page=1': {
    items: [
      {
        id: '1',
        email: 'priya.sharma@example.com',
        name: 'Priya Sharma',
        role: 'CUSTOMER',
        status: 'ACTIVE',
        joinedAt: '2026-12-21T06:00:00Z',
      },
    ],
    page: 1,
    size: 50,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/admin/audit': {
    items: [
      {
        id: 'e1',
        happenedAt: '2026-12-21T05:00:00Z',
        actor: 'ADMIN',
        actorId: 'a1',
        action: 'SKU_CHANGED',
        subject: '1',
        changes: [{ field: 'PRICE_PAISE', before: '3499900', after: '3299900' }],
        requestId: 'r1',
      },
    ],
    nextCursor: null,
  },
  '/api/v1/admin/users?role=ADMIN&size=100': {
    items: [
      {
        id: 'a1',
        email: 'ramesh@example.com',
        name: 'Ramesh Gupta',
        role: 'ADMIN',
        status: 'ACTIVE',
        joinedAt: '2026-09-13T10:00:00Z',
      },
    ],
    page: 1,
    size: 100,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/admin/users/1': {
    id: '1',
    email: 'priya.sharma@example.com',
    name: 'Priya Sharma',
    role: 'CUSTOMER',
    status: 'ACTIVE',
    joinedAt: '2026-12-21T06:00:00Z',
    signsInWithPassword: true,
    signsInWithGoogle: false,
    authenticatorSetUp: false,
  },
  '/api/v1/admin/catalog/skus/on-sale?size=100': {
    items: [
      { sku: '1', code: 'A56', product: '1', productName: 'Galaxy A56', choices: 'Black' },
      { sku: '2', code: 'A56-B', product: '1', productName: 'Galaxy A56', choices: 'Blue' },
    ],
    nextCursor: null,
  },
  '/api/v1/admin/inventory/stock?sku=1&sku=2': {
    items: [
      { sku: '1', onHand: 10, reserved: 2, available: 8 },
      { sku: '2', onHand: 3, reserved: 2, available: 1 },
    ],
  },
  '/api/v1/admin/inventory/stock/1/movements': {
    items: [
      {
        id: 'm3',
        at: '2026-12-21T06:00:00Z',
        reason: 'ADJUSTMENT',
        cause: 'DAMAGED',
        changeOnHand: -1,
        changeReserved: 0,
        onHandAfter: 10,
        reservedAfter: 2,
        admin: 'a2',
        order: null,
        note: null,
      },
      {
        id: 'm2',
        at: '2026-12-21T05:30:00Z',
        reason: 'RESERVE',
        cause: null,
        changeOnHand: 0,
        changeReserved: 2,
        onHandAfter: 10,
        reservedAfter: 2,
        admin: null,
        order: 'o1',
        note: null,
      },
      {
        id: 'm1',
        at: '2026-12-21T05:00:00Z',
        reason: 'RECEIPT',
        cause: null,
        changeOnHand: 10,
        changeReserved: 0,
        onHandAfter: 10,
        reservedAfter: 0,
        admin: 'a1',
        order: null,
        note: 'Bill 42 from Acme',
      },
    ],
    nextCursor: 'm1',
  },
  '/api/v1/admin/inventory/stock/1/movements?cursor=m1': {
    items: [
      {
        id: 'm0',
        at: '2026-12-20T05:00:00Z',
        reason: 'ADJUSTMENT',
        cause: 'COUNT_CORRECTION',
        changeOnHand: 1,
        changeReserved: 0,
        onHandAfter: 1,
        reservedAfter: 0,
        admin: null,
        order: null,
        note: 'Found behind the shelf',
      },
    ],
    nextCursor: null,
  },
  '/api/v1/admin/orders/summary': {
    toPack: { orders: 3, inCash: 2, cashToCollectPaise: 6009600 },
    packed: { orders: 1 },
    cashToCome: { orders: 1, totalPaise: 174900 },
    placedToday: {
      from: '2026-12-23',
      to: '2026-12-23',
      orders: 2,
      totalPaise: 6004700,
      byStatus: [
        { status: 'PENDING_PAYMENT', orders: 1, totalPaise: 2999900 },
        { status: 'CONFIRMED', orders: 1, totalPaise: 3004800 },
      ],
    },
    placedInSevenDays: {
      from: '2026-12-17',
      to: '2026-12-23',
      orders: 4,
      totalPaise: 12009400,
      byStatus: [
        { status: 'PENDING_PAYMENT', orders: 1, totalPaise: 2999900 },
        { status: 'CONFIRMED', orders: 3, totalPaise: 9009500 },
      ],
    },
  },
  '/api/v1/admin/orders?page=1': {
    items: [
      {
        number: 'PK2612-00042',
        placedAt: '2026-12-22T09:30:00Z',
        status: 'CONFIRMED',
        paymentMethod: 'CASH_ON_DELIVERY',
        paymentStatus: 'COD_PENDING',
        units: 2,
        totalPaise: 5999800,
        lines: 1,
        first: { name: 'Galaxy A56', brand: 'Samsung', choices: 'Black', picture: null },
      },
    ],
    page: 1,
    size: 50,
    totalItems: 1,
    totalPages: 1,
  },
  // The page of the export only asks whether an admin asks (#158).
  '/api/v1/admin/invoices?size=1': {
    items: [],
    page: 1,
    size: 1,
    totalItems: 0,
    totalPages: 0,
  },
  '/api/v1/admin/invoices?page=1': {
    items: [
      {
        number: 'PK/26-27/000123',
        issuedAt: '2026-12-22T09:30:00Z',
        orderNumber: 'PK2612-00042',
        placeOfSupply: 'KARNATAKA',
        totalPaise: 5999800,
        gstPaise: 915224,
        creditNote: null,
      },
    ],
    page: 1,
    size: 50,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/admin/orders/PK2612-00042': {
    number: 'PK2612-00042',
    placedAt: '2026-12-22T09:30:00Z',
    status: 'PACKED',
    paymentMethod: 'CASH_ON_DELIVERY',
    paymentStatus: 'COD_PENDING',
    shopperId: '1',
    lines: [
      {
        name: 'Galaxy A56',
        brand: 'Samsung',
        choices: 'Black',
        picture: null,
        quantity: 2,
        unitPricePaise: 2999900,
        amountPaise: 5999800,
      },
    ],
    units: 2,
    goodsPaise: 5999800,
    couponCode: 'DIWALI10',
    discountPaise: 500000,
    deliveryFeePaise: 0,
    cashFeePaise: 4900,
    totalPaise: 5504700,
    supply: 'BETWEEN_STATES',
    cgstPaise: 0,
    sgstPaise: 0,
    igstPaise: 839700,
    deliverTo: {
      name: 'Priya Sharma',
      phone: '9876543210',
      line1: 'Flat 4B, Lotus Apartments',
      line2: null,
      landmark: null,
      city: 'Pune',
      state: 'MAHARASHTRA',
      pincode: '411045',
      district: 'Pune',
    },
    fewestDays: 2,
    mostDays: 4,
    payments: [],
    refunds: [],
    // A packed order in cash, which an admin may still cancel (#153) or ship with a courier (#149).
    allowedMoves: ['SHIPPED', 'CANCELLED'],
    refundIfCancelledPaise: 0,
    shipRequest: null,
    shipment: null,
    // Not delivered yet, so no cash to record (#150).
    mayRecordCash: false,
    cashCollection: null,
    // Not shipped yet, so it cannot come back, and has nothing that came back nor a credit note (#152).
    refundIfSentBackPaise: null,
    sentBack: null,
    creditNoteNumber: null,
    // Not delivered yet, so no return may be asked for (#151).
    returnLastDay: null,
    returnWindowOpen: false,
    returnAsked: null,
    // No return asked for, so none to accept, and nothing came back of one (#401).
    refundIfReturnedPaise: null,
    returned: null,
    // Not returned, so no cash owed, and none paid back (#402).
    mayRecordPayback: false,
    cashPayback: null,
    // No tracking number corrected (#453).
    trackingCorrections: [],
    history: [
      {
        from: null,
        to: 'CONFIRMED',
        by: 'SHOPPER',
        byId: '1',
        note: null,
        reason: null,
        at: '2026-12-22T09:30:00Z',
      },
      {
        from: 'CONFIRMED',
        to: 'PACKED',
        by: 'ADMIN',
        byId: 'a1',
        note: 'Packed with a spare charger',
        reason: null,
        at: '2026-12-22T11:00:00Z',
      },
    ],
  },
  '/api/v1/admin/users/names?id=1&id=a1': {
    items: [
      { id: '1', name: 'Priya Sharma' },
      { id: 'a1', name: 'Ramesh Gupta' },
    ],
  },
  '/api/v1/admin/users/names?id=a2&id=a1': {
    items: [
      { id: 'a1', name: 'Ramesh Gupta' },
      { id: 'a2', name: 'Sunita Rao' },
    ],
  },
  // The queue of reviews (#161), one at a time in look B (#428): one that waits, every review, and the admin home's
  // count of them.
  '/api/v1/admin/reviews?status=PENDING&sort=OLDEST&page=1&size=6': {
    items: [WAITING_REVIEW],
    page: 1,
    size: 6,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/admin/reviews?page=1': {
    items: [WAITING_REVIEW],
    page: 1,
    size: 20,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/admin/reviews?status=PENDING&size=1': {
    items: [WAITING_REVIEW],
    page: 1,
    size: 1,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/admin/reviews/1': {
    ...WAITING_REVIEW,
    status: 'PUBLISHED',
    decidedAt: '2026-12-27T10:00:00Z',
    decidedBy: 'a1',
  },
  '/api/v1/admin/users/names?id=a1': { items: [{ id: 'a1', name: 'Ramesh Gupta' }] },
  // Nobody reviewed it yet (#160).
  // The stars on the cards of the lists above (#396).
  '/api/v1/reviews/summaries?product=0190a1b2-0000-7000-8000-00000000a560': {
    items: [{ product: '0190a1b2-0000-7000-8000-00000000a560', count: 12, averageTenths: 43 }],
  },
  '/api/v1/reviews?product=0190a1b2-0000-7000-8000-00000000a560': {
    summary: null,
    items: [],
    nextCursor: null,
  },
  '/api/v1/availability?sku=v-black&sku=v-blue': {
    items: [
      { sku: 'v-black', inStock: true },
      { sku: 'v-blue', inStock: false },
    ],
  },
  '/api/v1/admin/catalog/brands': { items: [{ id: '1', version: 0, slug: 'boat', name: 'boAt' }] },
  '/api/v1/admin/shipping/couriers': { items: [SWIFT] },
  '/api/v1/admin/shipping/couriers/1': SWIFT,
  '/api/v1/admin/promotions/coupons': { items: [DIWALI] },
  '/api/v1/admin/promotions/coupons/1': DIWALI,
  '/api/v1/admin/catalog/categories': { items: [PHONES] },
  '/api/v1/admin/catalog/categories/1': {
    category: PHONES,
    fields: [COLOUR],
    look: { icon: 'PHONE', picture: null },
  },
  '/api/v1/admin/catalog/categories/2': {
    category: { ...PHONES, id: '2', slug: 'covers', name: 'Covers', parent: '1' },
    fields: [],
    look: { icon: null, picture: null },
  },
  '/api/v1/admin/inventory/delivery-areas': {
    version: 0,
    pincodes: 0,
    withoutPoint: 0,
    items: [EVERYWHERE_ELSE],
  },
  '/api/v1/admin/inventory/delivery-areas/places': { items: [] },
  '/api/v1/admin/inventory/delivery-areas/1': {
    ...EVERYWHERE_ELSE,
    parts: { states: [], districts: [], pincodes: [], circles: [] },
    answered: [],
    unknownPincodes: [],
  },
  '/api/v1/cart': {
    lines: [
      {
        sku: 'v-black',
        slug: 'samsung-galaxy-a56',
        name: 'Galaxy A56',
        brand: 'Samsung',
        choices: 'Black',
        options: { colour: 'Black' },
        picture: {
          files: [{ address: 'https://media.shop.test/a-320.jpg', width: 320, height: 240 }],
          alt: 'Galaxy A56 from the front',
        },
        quantity: 2,
        onSale: true,
        pricePaise: 2999900,
        mrpPaise: 3499900,
        discountPercent: 14,
        amountPaise: 5999800,
      },
    ],
    units: 2,
    subtotalPaise: 5999800,
  },
  '/api/v1/me': { email: 'priya@example.com', role: 'ADMIN', hasPassword: true },
  '/api/v1/me/authenticator': { setUp: true },
  '/api/v1/me/deletion': { confirmWith: 'PASSWORD', orders: [] },
  '/api/v1/me/consents': {
    terms: { version: 'draft', acceptedAt: '2026-12-22T09:35:00Z' },
    marketingEmails: { given: false, since: null },
  },
  '/api/v1/wishlist': { items: [] },
  '/api/v1/orders?page=1': {
    items: [
      {
        number: 'PK2612-00042',
        placedAt: '2026-12-22T09:30:00Z',
        status: 'CONFIRMED',
        units: 2,
        totalPaise: 5999800,
        lines: 1,
        first: { name: 'Galaxy A56', brand: 'Samsung', choices: 'Black', picture: null },
      },
    ],
    page: 1,
    size: 10,
    totalItems: 1,
    totalPages: 1,
  },
  '/api/v1/orders/PK2612-00042': {
    number: 'PK2612-00042',
    placedAt: '2026-12-22T09:30:00Z',
    status: 'CONFIRMED',
    paymentMethod: 'CASH_ON_DELIVERY',
    paymentStatus: 'COD_PENDING',
    history: [{ from: null, to: 'CONFIRMED', at: '2026-12-22T09:30:00Z' }],
    payNow: 'NOT_WAITING',
    payBefore: null,
    cancellable: true,
    shipment: null,
    lines: [
      {
        name: 'Galaxy A56',
        brand: 'Samsung',
        choices: 'Black',
        picture: {
          files: [{ address: 'https://media.shop.test/a-320.jpg', width: 320, height: 240 }],
          alt: 'Galaxy A56 from the front',
        },
        quantity: 2,
        unitPricePaise: 2999900,
        amountPaise: 5999800,
      },
    ],
    units: 2,
    goodsPaise: 5999800,
    discountPaise: 0,
    deliveryFeePaise: 0,
    cashFeePaise: 0,
    totalPaise: 5999800,
    supply: 'BETWEEN_STATES',
    cgstPaise: 0,
    sgstPaise: 0,
    igstPaise: 915224,
    deliverTo: {
      name: 'Priya Sharma',
      phone: '9876543210',
      line1: 'Flat 4B, Lotus Apartments',
      line2: null,
      landmark: null,
      city: 'Pune',
      state: 'MAHARASHTRA',
      pincode: '411045',
      district: 'Pune',
    },
    fewestDays: 2,
    mostDays: 4,
  },
  '/api/v1/me/addresses': {
    items: [
      {
        id: '1',
        name: 'Priya Sharma',
        phone: '9876543210',
        line1: 'Flat 4B, Lotus Apartments',
        line2: null,
        landmark: null,
        city: 'Pune',
        state: 'MAHARASHTRA',
        pincode: '411045',
      },
    ],
  },
  '/api/v1/me/sessions': {
    items: [
      {
        id: '1',
        browser: null,
        signedInAt: '2026-12-20T09:35:00Z',
        lastUsedAt: '2026-12-20T09:35:00Z',
        current: true,
      },
    ],
  },
}

let api: Server
let received: { call: string; headers: IncomingHttpHeaders }[] = []
let reports: string[] = []
let website: ChildProcess
let shop: string

beforeAll(async () => {
  // Nothing listens on port 1, so a build that needs the API fails.
  execFileSync(process.execPath, [NEXT, 'build'], {
    env: { ...env, API_INTERNAL_URL: 'http://127.0.0.1:1' },
    stdio: 'pipe',
  })
  api = createServer((request, response) => {
    received.push({ call: request.url!, headers: request.headers })
    if (request.url === '/api/v1/error-reports') {
      void text(request).then((report) => reports.push(report))
      return response.writeHead(204).end()
    }
    const refuse = (status: number, code: string) => {
      const problem = { code, status, requestId: 'r', title: '', type: '' }
      response.writeHead(status, { 'Content-Type': 'application/problem+json' })
      response.end(JSON.stringify(problem))
    }
    if (request.headers.cookie === 'session=old') return refuse(401, 'unauthenticated')
    const answer = ANSWERS[request.url!] ?? waiting(request.url!)
    if (!answer && request.url!.startsWith('/api/v1/products/'))
      return refuse(404, 'product_not_found')
    if (!answer && request.url!.startsWith('/api/v1/admin/users/'))
      return refuse(404, 'account_not_found')
    if (!answer && request.url!.startsWith('/api/v1/admin/promotions/coupons/'))
      return refuse(404, 'coupon_not_found')
    if (!answer && request.url!.startsWith('/api/v1/orders/')) return refuse(404, 'order_not_found')
    if (!answer && request.url!.startsWith('/api/v1/admin/orders/'))
      return refuse(404, 'order_not_found')
    if (!answer && request.url!.startsWith('/api/v1/admin/shipping/couriers/'))
      return refuse(404, 'courier_not_found')
    if (!answer && request.url!.startsWith('/api/v1/admin/reviews/'))
      return refuse(404, 'review_not_found')
    response
      .setHeader('Content-Type', 'application/json')
      .end(JSON.stringify(answer ?? { status: 'UP' }))
  })
  await once(api.listen(0, '127.0.0.1'), 'listening')
  website = startWebsite(`http://127.0.0.1:${(api.address() as AddressInfo).port}`)
  shop = await addressOf(website)
}, 120_000)

afterAll(async () => {
  website.kill()
  await once(website, 'exit')
  api.close()
})

/** What our API does after a change in the catalog. */
const reportChange = (secret: string, tag: string) =>
  fetch(`${shop}/internal/revalidate`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${secret}` },
    body: JSON.stringify({ tags: [tag] }),
  })

/** An order that waits for its payment online, PK2612-00043: the cash order of the shop, paid otherwise. */
function waiting(url: string): object | undefined {
  if (url !== '/api/v1/orders/PK2612-00043') return undefined
  return {
    ...ANSWERS['/api/v1/orders/PK2612-00042'],
    number: 'PK2612-00043',
    status: 'PENDING_PAYMENT',
    paymentMethod: 'ONLINE',
    paymentStatus: 'AWAITING',
    cashFeePaise: 0,
    history: [{ from: null, to: 'PENDING_PAYMENT', at: '2026-12-22T09:30:00Z' }],
    payNow: 'YES',
    payBefore: '2026-12-22T09:55:00Z',
  }
}

describe('the addresses of the website', () => {
  it.each([
    ['/', 'Electronics online in India'],
    ['/login', 'Sign in'],
    ['/login/code', 'Enter your code'],
    ['/register', 'Create your account'],
    ['/verify-email', 'Confirm your email address'],
    ['/forgot-password', 'Forgot your password?'],
    ['/reset-password', 'Choose a new password'],
    ['/account', 'My account'],
    ['/account/addresses', 'Your addresses'],
    ['/account/addresses/new', 'Add an address'],
    ['/account/addresses/1', 'Change an address'],
    ['/account/security', 'Security'],
    ['/account/delete', 'Delete your account'],
    ['/account/deleted', 'Your account is deleted'],
    ['/account/wishlist', 'Your wishlist'],
    ['/account/orders', 'Your orders'],
    ['/account/orders/PK2612-00042', 'Order PK2612-00042'],
    ['/about', `About ${SHOP_NAME}`],
    ['/search', 'Search'],
    ['/search?q=galaxy', 'Results for “galaxy”'],
    ['/compare', 'Nothing to compare yet'],
    ['/cart', 'Your cart'],
    ['/checkout', 'Checkout'],
    ['/orders/PK2612-00042/confirmation', 'Thank you, your order is placed'],
    ['/orders/PK2612-00043/pay', 'Pay for your order'],
    ['/account/orders/PK2612-00043', 'Order PK2612-00043'],
    ['/orders/PK2612-00043/confirmation', 'Your order waits for its payment'],
    ['/compare?product=a56&product=a17', 'Compare products'],
    ['/c/phones', 'Phones'],
    ['/c/phones?brand=samsung', 'Phones'],
    ['/brands/samsung', 'Samsung'],
    ['/p/samsung-galaxy-a56', 'Galaxy A56'],
    ['/p/samsung-galaxy-a56?spec=colour:Blue&spec=size:XL', 'Galaxy A56'],
    // The start of the admin area, as the menu names it (#424). Its tab still says "Admin".
    ['/admin', 'Start'],
    ['/admin/products', 'Products'],
    ['/admin/products/new', 'Add a product'],
    ['/admin/products/1', 'Galaxy A56'],
    ['/admin/products/1/edit', 'Change Galaxy A56'],
    ['/admin/products/1/pictures', 'Pictures of Galaxy A56'],
    ['/admin/products/1/specifications', 'Specifications of Galaxy A56'],
    ['/admin/products/1/versions/new', 'Add a version'],
    ['/admin/products/1/versions/1', 'Change A56'],
    ['/admin/products/1/versions/1/stock', 'Stock of Galaxy A56'],
    ['/admin/low-stock', 'Low stock'],
    ['/admin/orders', 'Orders'],
    ['/admin/orders/PK2612-00042', 'Order PK2612-00042'],
    ['/admin/orders/PK2612-00042/packing-slip', 'Packing slip'],
    ['/admin/users', 'Accounts'],
    // Look B of #428: the name is the title of an account, and its email address stands below it.
    ['/admin/users/1', 'Priya Sharma'],
    ['/admin/audit', 'History of changes'],
    ['/admin/brands', 'Brands'],
    ['/admin/brands/1', 'boAt'],
    ['/admin/categories', 'Categories'],
    ['/admin/categories/new', 'Add a category'],
    ['/admin/categories/1', 'Phones'],
    ['/admin/categories/1/specifications/new', 'Add a specification'],
    ['/admin/categories/1/specifications/1', 'Change Colour'],
    ['/admin/delivery-areas', 'Delivery areas'],
    ['/admin/delivery-areas/new', 'Add a delivery area'],
    ['/admin/delivery-areas/1', 'Everywhere else'],
    ['/admin/news-bar', 'News bar'],
    ['/admin/delivery-fee', 'Delivery fee'],
    ['/admin/cash-on-delivery', 'Cash on Delivery'],
    ['/admin/couriers', 'Couriers'],
    ['/admin/couriers/new', 'Add a courier'],
    ['/admin/couriers/1', 'Swift Parcels'],
    ['/admin/coupons', 'Coupons'],
    ['/admin/coupons/new', 'Add a coupon'],
    ['/admin/coupons/1', 'DIWALI10'],
    ['/admin/invoices', 'Invoices'],
    ['/admin/invoices/gstr-1', 'Numbers for your accountant'],
    ['/admin/tax-settings', 'Tax settings'],
    ['/admin/reviews', 'Reviews'],
    ['/admin/reviews/every', 'Every review'],
    ['/admin/reviews/1', 'Review of Samsung Galaxy A56'],
  ])('%s answers with a page built on the server', async (path, heading) => {
    const answer = await fetch(shop + path)

    expect(answer.status).toBe(200)
    const html = await answer.text()
    expect(read(/<h1[^>]*>(.*?)<\/h1>/.exec(html)?.[1])).toBe(heading)
    expect(html).toMatch(/<html[^>]* lang="en-IN"/)
  })

  // W7 of docs/design/test/issue-141-retry-payment.md: "Pay now" stands in the page that the server sends, as a plain
  // link that loads the pay page from the beginning, so that it works without our script and brings that page's policy.
  it.each(['/account/orders/PK2612-00043', '/orders/PK2612-00043/confirmation'])(
    '%s offers "Pay now" for the order that waits',
    async (path) => {
      const html = await (await fetch(shop + path)).text()

      expect(html).toMatch(/<a href="\/orders\/PK2612-00043\/pay"[^>]*>Pay now<\/a>/)
      // 25 minutes after it was placed, in India.
      expect(read(html)).toContain('Your order waits for its payment until 3:25 pm.')
    },
  )

  it.each(['/account/orders/PK2612-00042', '/orders/PK2612-00042/confirmation'])(
    '%s offers no payment for an order in cash',
    async (path) => {
      expect(await (await fetch(shop + path)).text()).not.toContain('Pay now')
    },
  )

  it.each([
    '/nothing-here',
    '/p/a-phone',
    '/p/Samsung-Galaxy-A56',
    '/p/samsung%2Fgalaxy',
    '/c/toasters',
    '/brands/nokia',
    '/store',
    '/product/65a1b2c3',
    '/account/addresses/2',
    '/orders/PK2612-00099/confirmation',
    '/orders/not-a-number/confirmation',
    '/orders/PK2612-00099/pay',
    '/account/orders/PK2612-00099',
    '/admin/categories/1/specifications/2',
    '/admin/brands/2',
    '/admin/couriers/2',
    '/admin/couriers/not-an-id',
    '/admin/coupons/2',
    '/admin/reviews/2',
    '/admin/orders/PK2612-00099',
    '/admin/orders/PK2612-00099/packing-slip',
    '/admin/users/2',
    '/admin/users/not-an-id',
    '/admin/products/1/versions/2',
    '/admin/products/1/versions/2/stock',
  ])('%s is not found, and says so to search engines too', async (path) => {
    const answer = await fetch(shop + path)

    expect(answer.status).toBe(404)
    const html = await answer.text()
    expect(html).toContain('We could not find this page')
    expect(html).toMatch(/<meta name="robots" content="noindex"/)
  })

  // A8 of #140: only Razorpay's servers call the API's door for their messages, never a page.
  it("never calls the door for Razorpay's messages", () => {
    expect(received.length).toBeGreaterThan(0)
    expect(received.filter(({ call }) => call.startsWith('/api/v1/webhooks/'))).toEqual([])
    const written = globSync(['src/**/*.ts', 'src/**/*.tsx']).filter(
      (file) => !file.endsWith('schema.d.ts'),
    )
    expect(written.length).toBeGreaterThan(0)
    expect(written.filter((file) => readFileSync(file, 'utf8').includes('/webhooks/'))).toEqual([])
  })
})

/** What leaves for Sentry from here goes to the API first (#178). */
describe('a page that breaks on the server', () => {
  it('is told to the API with nothing about the shopper', async () => {
    reports = []

    const answer = await fetch(`${shop}/p/without-versions?email=asha@example.com`, {
      headers: { Cookie: 'asha=1', 'User-Agent': 'the browser of Asha' },
    })

    expect(answer.status).toBe(500)
    // The title of the page and the page itself break at the same line. The API makes one report of both.
    await expect.poll(() => reports).toHaveLength(2)
    expect(reports.join()).not.toMatch(/asha|without-versions/i)
    const [title, page] = reports.map((report) => JSON.parse(report) as ErrorReport)
    expect(page).toEqual({
      where: 'SERVER',
      name: 'TypeError',
      code: null,
      page: '/p/[slug]',
      reference: expect.stringMatching(/^[0-9]+/) as string,
      frames: expect.any(Array) as [],
    })
    expect(page!.frames[0]!.file).toMatch(/^server\/chunks\//)
    expect(page!.frames[0]).toEqual(title!.frames[0])
  })

  it('is not told when the API said no by itself', async () => {
    reports = []

    expect((await fetch(`${shop}/p/nothing-like-it`)).status).toBe(404)
    expect((await fetch(`${shop}/account`, { headers: { Cookie: 'session=old' } })).url).toContain(
      '/login',
    )
    // One that is told, after them: whatever they had to tell would be here before it.
    await fetch(`${shop}/p/without-versions`)

    await expect.poll(() => reports.length).toBeGreaterThan(0)
    expect(reports.every((report) => report.includes('TypeError'))).toBe(true)
  })
})

describe('a page for everyone', () => {
  // The menu, and the page itself.
  it.each([
    ['/', 'home', ['/api/v1/categories', '/api/v1/products?size=12']],
    [
      '/c/phones',
      'category:phones',
      ['/api/v1/categories', '/api/v1/categories/phones/products?page=1'],
    ],
    [
      '/brands/samsung',
      'brand:samsung',
      ['/api/v1/brands', '/api/v1/brands/samsung/products?page=1', '/api/v1/categories'],
    ],
    // Its reviews are kept with it, and asked again when one that was published changes (#160).
    [
      '/p/samsung-galaxy-a56',
      'product:samsung-galaxy-a56',
      [
        '/api/v1/categories',
        '/api/v1/products/samsung-galaxy-a56',
        '/api/v1/reviews?product=0190a1b2-0000-7000-8000-00000000a560',
      ],
    ],
    // The name of its brand, for example, which no review shows.
    [
      '/p/samsung-galaxy-a56',
      'products',
      ['/api/v1/categories', '/api/v1/products/samsung-galaxy-a56'],
    ],
  ])('%s asks the API once for all visitors, and again after a change', async (path, tag, once) => {
    // The stock is asked anew for each visit, see below.
    const calls = () =>
      received
        .map(({ call }) => call)
        .filter((call) => !call.startsWith('/api/v1/availability'))
        .sort()
    // Everything that the page needs is kept, whichever test ran before.
    await fetch(shop + path)
    // Everything that stands in the menu.
    await reportChange(SECRET, 'home')
    await reportChange(SECRET, tag)
    received = []

    for (const visitor of ['a=1', 'a=2']) {
      const html = await (await fetch(shop + path, { headers: { Cookie: visitor } })).text()
      // For somebody without JavaScript, and for search engines.
      expect(html.replace(/<script[^]*?<\/script>/g, '')).toMatch(/Galaxy A56<.*₹29,999</)
    }
    expect(calls()).toEqual(once)
    for (const { headers } of received) expect(headers).not.toHaveProperty('cookie')

    expect((await reportChange('wrong', tag)).status).toBe(401)
    await fetch(shop + path)
    expect(calls()).toEqual(once)

    expect((await reportChange(SECRET, tag)).status).toBe(204)
    await fetch(shop + path)
    const products = once.find((call) => /\/products[?/]/.test(call))
    expect(calls().filter((call) => call === products)).toHaveLength(2)
  })

  // Row W9 of docs/design/test/issue-171-seller-details-footer.md: the footer of every page says who sells, from
  // one answer that is kept for all visitors until admins change it.
  it('asks once for the seller of every page, without a cookie, and again after a change', async () => {
    const asked = () => received.filter(({ call }) => call === '/api/v1/seller')
    await fetch(shop + '/')
    await reportChange(SECRET, 'seller')
    received = []

    for (const [path, visitor] of [
      ['/', 'a=1'],
      ['/c/phones', 'a=2'],
      ['/login', 'a=3'],
      ['/no-such-page', 'a=4'],
    ] as const) {
      const html = await (await fetch(shop + path, { headers: { Cookie: visitor } })).text()
      expect(html, path).toMatch(/>Sample Traders<.*>09AAAAA0000A1Z0<.*href="tel:\+919876543210"/)
    }
    expect(asked()).toHaveLength(1)
    expect(asked()[0]!.headers).not.toHaveProperty('cookie')

    await fetch(shop + '/')
    expect(asked()).toHaveLength(1)
    expect((await reportChange(SECRET, 'seller')).status).toBe(204)
    await fetch(shop + '/c/phones')
    expect(asked()).toHaveLength(2)
  })

  // Row W9 of docs/design/test/issue-438-news-bar.md: the bar above the header of every page, from one answer that is
  // kept for all visitors until an admin writes another sentence.
  it('asks once for the news above every page, without a cookie, and again after a change', async () => {
    const asked = () => received.filter(({ call }) => call === '/api/v1/news-bar')
    await fetch(shop + '/')
    await reportChange(SECRET, 'news-bar')
    received = []

    for (const [path, visitor] of [
      ['/', 'a=1'],
      ['/c/phones', 'a=2'],
      ['/login', 'a=3'],
      ['/no-such-page', 'a=4'],
    ] as const) {
      const html = await (await fetch(shop + path, { headers: { Cookie: visitor } })).text()
      expect(html, path).toMatch(/aria-label="News".*>No deliveries on 26 January\.<.*<header/)
    }
    expect(asked()).toHaveLength(1)
    expect(asked()[0]!.headers).not.toHaveProperty('cookie')

    await reportChange(SECRET, 'seller')
    await fetch(shop + '/')
    expect(asked()).toHaveLength(1)
    expect((await reportChange(SECRET, 'news-bar')).status).toBe(204)
    await fetch(shop + '/c/phones')
    expect(asked()).toHaveLength(2)
  })

  // Row K1 of docs/design/test/issue-396-stars-on-cards.md: review names the page of a product when a review of it is
  // published or goes. Every list that shows the product asks for its stars again, and for nothing else.
  it.each(['/', '/c/phones', '/brands/samsung'])(
    '%s asks again only for the stars when a review of one of its products is published',
    async (path) => {
      await fetch(shop + path)
      received = []

      const seen = async (visitor: string) => {
        const html = await (await fetch(shop + path, { headers: { Cookie: visitor } })).text()
        return html.replace(/<script[^]*?<\/script>/g, '')
      }
      expect(await seen('a=1')).toContain('>4.3 out of 5, from 12 reviews<')
      expect(received.map(({ call }) => call)).toEqual([])

      expect((await reportChange(SECRET, 'product:another')).status).toBe(204)
      await seen('a=1')
      expect(received.map(({ call }) => call)).toEqual([])

      expect((await reportChange(SECRET, 'product:samsung-galaxy-a56')).status).toBe(204)
      for (const visitor of ['a=1', 'a=2']) await seen(visitor)
      expect(received.map(({ call }) => call)).toEqual([
        '/api/v1/reviews/summaries?product=0190a1b2-0000-7000-8000-00000000a560',
      ])
      expect(received[0]!.headers).not.toHaveProperty('cookie')
    },
  )

  // Row K2: such a list is not kept, and neither are its stars. The API counts them for the visitor who asks.
  it.each(['/c/phones?brand=samsung', '/search?q=galaxy'])(
    'asks for the stars of %s anew for every visit, without a cookie',
    async (path) => {
      received = []

      for (const visitor of ['203.0.113.1', '203.0.113.2'])
        await fetch(shop + path, { headers: { Cookie: 'a=1', 'X-Forwarded-For': visitor } })

      const asked = received.filter(({ call }) => call.startsWith('/api/v1/reviews/summaries'))
      expect(asked.map(({ headers }) => headers['x-forwarded-for'])).toEqual([
        '203.0.113.1',
        '203.0.113.2',
      ])
      for (const { headers } of asked) expect(headers).not.toHaveProperty('cookie')
    },
  )

  // It changes with every sale. Kept, it could claim stock that was sold an hour ago.
  it('asks for the stock of all versions anew for every visit, without a cookie', async () => {
    await fetch(shop + '/p/samsung-galaxy-a56')
    received = []

    const stock = []
    for (const [visitor, colour] of [
      ['203.0.113.1', 'Black'],
      ['203.0.113.2', 'Blue'],
    ] as const) {
      const html = await (
        await fetch(`${shop}/p/samsung-galaxy-a56?spec=colour:${colour}`, {
          headers: { Cookie: 'a=1', 'X-Forwarded-For': visitor, 'X-Request-Id': `visit-${colour}` },
        })
      ).text()
      stock.push(/role="status"[^>]*>(In stock|Out of stock)</.exec(html)?.[1])
    }

    expect(stock).toEqual(['In stock', 'Out of stock'])
    const asked = received.filter(({ call }) => call.startsWith('/api/v1/availability'))
    expect(asked.map(({ call }) => call)).toEqual([
      '/api/v1/availability?sku=v-black&sku=v-blue',
      '/api/v1/availability?sku=v-black&sku=v-blue',
    ])
    // So the API limits a flood of pages, and both logs name the same visit.
    expect(asked.map(({ headers }) => headers['x-forwarded-for'])).toEqual([
      '203.0.113.1',
      '203.0.113.2',
    ])
    expect(asked.map(({ headers }) => headers['x-request-id'])).toEqual([
      'visit-Black',
      'visit-Blue',
    ])
    for (const { headers } of asked) expect(headers).not.toHaveProperty('cookie')
    expect(received.filter(({ call }) => call.includes('galaxy'))).toHaveLength(0)
  })

  // Otherwise every version, and every address that somebody makes up, would be an answer of its own.
  it('keeps one answer for all versions of a product', async () => {
    await reportChange(SECRET, 'product:samsung-galaxy-a56')
    received = []

    const prices = []
    for (const colour of ['Black', 'Blue', 'Pink']) {
      const html = await (await fetch(`${shop}/p/samsung-galaxy-a56?spec=colour:${colour}`)).text()
      prices.push(/role="status"[^₹]*(₹[\d,]+)/.exec(html)?.[1])
    }

    expect(prices).toEqual(['₹29,999', '₹30,999', '₹29,999'])
    expect(received.filter(({ call }) => call.includes('galaxy'))).toHaveLength(1)
  })

  // There is no end to them, and they would push out what everybody needs.
  it.each(['/c/phones?brand=samsung', '/compare?product=a56&product=a17'])(
    'keeps no answer for %s, and tells the API who asks',
    async (path) => {
      received = []

      for (const visitor of ['a=1', 'a=2'])
        await fetch(shop + path, { headers: { Cookie: visitor } })

      const asked = received.filter(({ call }) => call.includes(path.split('?')[1]!))
      expect(asked.map(({ headers }) => headers.cookie)).toEqual(['a=1', 'a=2'])
    },
  )
})

describe('what search engines and link previews see', () => {
  const seenAt = async (path: string) => {
    const answer = await fetch(shop + path)
    const html = await answer.text()
    const find = (pattern: RegExp) => read(pattern.exec(html)?.[1])
    return {
      title: find(/<title>([^<]*)<\/title>/),
      description: find(/<meta name="description" content="([^"]*)"/),
      address: find(/<link rel="canonical" href="([^"]*)"/),
      previewTitle: find(/<meta property="og:title" content="([^"]*)"/),
      picture: find(/<meta property="og:image" content="([^"]*)"/),
      site: find(/<meta property="og:site_name" content="([^"]*)"/),
      rule: answer.headers.get('X-Robots-Tag'),
    }
  }

  it('gives each page its own title and text', async () => {
    const pages = await Promise.all(
      [
        '/',
        '/about',
        '/search',
        '/compare',
        '/c/phones',
        '/brands/samsung',
        '/p/samsung-galaxy-a56',
        '/login',
        '/login/code',
        '/register',
        '/verify-email',
        '/forgot-password',
        '/reset-password',
        '/account',
        '/account/addresses',
        '/account/addresses/new',
        '/account/addresses/1',
        '/account/security',
        '/account/delete',
        '/account/deleted',
        '/account/wishlist',
        '/account/orders',
        '/account/orders/PK2612-00042',
        '/cart',
        '/checkout',
        '/orders/PK2612-00042/confirmation',
        '/admin',
        '/admin/products',
        '/admin/products/new',
        '/admin/products/1',
        '/admin/products/1/edit',
        '/admin/products/1/pictures',
        '/admin/products/1/specifications',
        '/admin/products/1/versions/new',
        '/admin/products/1/versions/1',
        '/admin/products/1/versions/1/stock',
        '/admin/orders',
        '/admin/orders/PK2612-00042',
        '/admin/orders/PK2612-00042/packing-slip',
        '/admin/users',
        '/admin/users/1',
        '/admin/audit',
        '/admin/brands',
        '/admin/brands/1',
        '/admin/categories',
        '/admin/categories/new',
        '/admin/categories/1',
        '/admin/categories/1/specifications/new',
        '/admin/categories/1/specifications/1',
        '/admin/couriers',
        '/admin/couriers/new',
        '/admin/couriers/1',
        '/admin/coupons',
        '/admin/coupons/new',
        '/admin/coupons/1',
        '/admin/news-bar',
        '/admin/delivery-fee',
        '/admin/cash-on-delivery',
        '/admin/invoices',
        '/admin/invoices/gstr-1',
        '/admin/tax-settings',
      ].map(seenAt),
    )

    expect(pages.map(({ title }) => title)).toEqual([
      `${SHOP_NAME} | Electronics online in India`,
      `About us | ${SHOP_NAME}`,
      `Search | ${SHOP_NAME}`,
      `Compare products | ${SHOP_NAME}`,
      `Phones | ${SHOP_NAME}`,
      `Samsung | ${SHOP_NAME}`,
      `Samsung Galaxy A56 | ${SHOP_NAME}`,
      `Sign in | ${SHOP_NAME}`,
      `Enter your code | ${SHOP_NAME}`,
      `Create your account | ${SHOP_NAME}`,
      `Confirm your email address | ${SHOP_NAME}`,
      `Forgot your password? | ${SHOP_NAME}`,
      `Choose a new password | ${SHOP_NAME}`,
      `My account | ${SHOP_NAME}`,
      `Your addresses | ${SHOP_NAME}`,
      `Add an address | ${SHOP_NAME}`,
      `Change an address | ${SHOP_NAME}`,
      `Security | ${SHOP_NAME}`,
      `Delete your account | ${SHOP_NAME}`,
      `Your account is deleted | ${SHOP_NAME}`,
      `Your wishlist | ${SHOP_NAME}`,
      `Your orders | ${SHOP_NAME}`,
      `One of your orders | ${SHOP_NAME}`,
      `Your cart | ${SHOP_NAME}`,
      `Checkout | ${SHOP_NAME}`,
      `Your order | ${SHOP_NAME}`,
      `Admin | ${SHOP_NAME}`,
      `Products | ${SHOP_NAME}`,
      `Add a product | ${SHOP_NAME}`,
      `A product | ${SHOP_NAME}`,
      `Change a product | ${SHOP_NAME}`,
      `Pictures of a product | ${SHOP_NAME}`,
      `Specifications of a product | ${SHOP_NAME}`,
      `Add a version | ${SHOP_NAME}`,
      `Change a version | ${SHOP_NAME}`,
      `Stock of a version | ${SHOP_NAME}`,
      `Orders | ${SHOP_NAME}`,
      `An order | ${SHOP_NAME}`,
      `Packing slip | ${SHOP_NAME}`,
      `Accounts | ${SHOP_NAME}`,
      `An account | ${SHOP_NAME}`,
      `History of changes | ${SHOP_NAME}`,
      `Brands | ${SHOP_NAME}`,
      `Change a brand | ${SHOP_NAME}`,
      `Categories | ${SHOP_NAME}`,
      `Add a category | ${SHOP_NAME}`,
      `Change a category | ${SHOP_NAME}`,
      `Add a specification | ${SHOP_NAME}`,
      `Change a specification | ${SHOP_NAME}`,
      `Couriers | ${SHOP_NAME}`,
      `Add a courier | ${SHOP_NAME}`,
      `A courier | ${SHOP_NAME}`,
      `Coupons | ${SHOP_NAME}`,
      `Add a coupon | ${SHOP_NAME}`,
      `A coupon | ${SHOP_NAME}`,
      `News bar | ${SHOP_NAME}`,
      `Delivery fee | ${SHOP_NAME}`,
      `Cash on Delivery | ${SHOP_NAME}`,
      `Invoices | ${SHOP_NAME}`,
      `Numbers for your accountant | ${SHOP_NAME}`,
      `Tax settings | ${SHOP_NAME}`,
    ])
    expect(new Set(pages.map(({ description }) => description)).size).toBe(pages.length)
    for (const { title, description, previewTitle } of pages) {
      expect(description).toMatch(/^.{40,160}$/)
      expect(`${title} ${description}`).not.toMatch(/\u2014/)
      expect(previewTitle).toBe(title)
    }
  })

  it('names one address for a page, whatever an advert added to it', async () => {
    expect((await seenAt('/')).address).toBe(SHOP_ADDRESS)
    expect((await seenAt('/about?utm_source=whatsapp')).address).toBe(`${SHOP_ADDRESS}/about`)
    expect((await seenAt('/p/samsung-galaxy-a56?spec=colour:Blue')).address).toBe(
      `${SHOP_ADDRESS}/p/samsung-galaxy-a56`,
    )
  })

  it('leads from a page that is no longer there to the first one', async () => {
    const answer = await fetch(`${shop}/c/phones?page=2`, { redirect: 'manual' })

    expect(answer.status).toBe(307)
    expect(answer.headers.get('Location')).toBe('/c/phones')
  })

  it('shows a picture that WhatsApp accepts', async () => {
    const { picture } = await seenAt('/about')
    expect(picture).toContain(`${SHOP_ADDRESS}/opengraph-image`)

    const answer = await fetch(picture!.replace(SHOP_ADDRESS, shop))
    expect(answer.headers.get('content-type')).toBe('image/png')
    expect((await answer.arrayBuffer()).byteLength).toBeLessThan(100_000)
  })

  it('shows the product itself when somebody sends one to a friend', async () => {
    const html = await (await fetch(`${shop}/p/samsung-galaxy-a56`)).text()

    const tags = [...html.matchAll(/<meta property="(og:[^"]*)" content="([^"]*)"/g)]
    expect(Object.fromEntries(tags.map(([, name, content]) => [name, read(content)]))).toEqual({
      'og:title': `Samsung Galaxy A56 | ${SHOP_NAME}`,
      'og:description': `Samsung Galaxy A56 from ${SHOP_NAME}, a family business in India. 5G: Yes. 12 months warranty. Country of origin: India.`,
      'og:site_name': SHOP_NAME,
      'og:locale': 'en_IN',
      'og:type': 'website',
      'og:image': 'https://media.shop.test/a-preview.jpg',
      'og:image:width': '1200',
      'og:image:height': '630',
      'og:image:alt': 'Galaxy A56 from the front',
    })
    // Exactly one picture, so no app has to choose.
    expect(tags.filter(([, name]) => name === 'og:image')).toHaveLength(1)
    expect(html.match(/<script type="application\/ld\+json">/g)).toHaveLength(1)
  })

  it.each(['/', '/c/phones', '/brands/samsung'])('shows our own picture for %s', async (path) => {
    const { picture, site } = await seenAt(path)
    expect(site).toBe(SHOP_NAME)
    expect(picture).toContain(`${SHOP_ADDRESS}/opengraph-image`)
  })

  it.each([
    '/login',
    '/login/code',
    '/register',
    '/verify-email',
    '/forgot-password',
    '/reset-password',
    '/account',
    '/account/delete',
    '/account/deleted',
    '/account/orders',
    '/account/orders/PK2612-00042',
    '/cart',
    '/checkout',
    '/orders/PK2612-00042/confirmation',
    '/orders/PK2612-00043/pay',
    '/search',
    '/compare',
    '/admin/orders',
  ])('%s stays out of search engines', async (path) => {
    expect((await seenAt(path)).rule).toBe('noindex')
  })

  it('lists the others for search engines', async () => {
    for (const path of ['/', '/about', '/c/phones', '/p/samsung-galaxy-a56', '/brands/samsung']) {
      expect((await seenAt(path)).rule).toBeNull()
    }
    expect(await (await fetch(`${shop}/robots.txt`)).text()).toBe(
      `User-Agent: *\nDisallow: /api/\n\nSitemap: ${SHOP_ADDRESS}/sitemap.xml\n`,
    )
  })

  it('names every page for everyone once in the sitemap, and asks the API only after a change', async () => {
    const read = async () => {
      const sitemap = await (await fetch(`${shop}/sitemap.xml`)).text()
      return [...sitemap.matchAll(/<loc>([^<]*)<\/loc>/g)].map(([, address]) => address)
    }
    await reportChange(SECRET, 'home')
    received = []

    // Two search engines.
    for (let visit = 0; visit < 2; visit++) {
      expect(await read()).toEqual([
        `${SHOP_ADDRESS}/`,
        `${SHOP_ADDRESS}/about`,
        `${SHOP_ADDRESS}/c/phones`,
        `${SHOP_ADDRESS}/brands/samsung`,
        `${SHOP_ADDRESS}/p/samsung-galaxy-a56`,
        `${SHOP_ADDRESS}/p/zorvex-pocket`,
      ])
    }
    const asked = () => received.map(({ call }) => call)
    expect(asked()).toEqual([
      '/api/v1/categories',
      '/api/v1/brands',
      '/api/v1/product-addresses',
      '/api/v1/product-addresses?cursor=samsung-galaxy-a56',
    ])

    await reportChange(SECRET, 'home')
    await read()
    expect(asked()).toHaveLength(8)
  })

  it('keeps every copy that is not the real shop out of search engines', async () => {
    const staging = startWebsite('http://127.0.0.1:1', {
      SITE_PUBLIC_URL: 'https://staging.shop.test',
    })
    onTestFinished(() => void staging.kill())

    const rules = await fetch(`${await addressOf(staging)}/robots.txt`)

    expect(await rules.text()).toBe('User-Agent: *\nDisallow: /\n\n')
  })
})

describe('what the browser may do', () => {
  const directivesOf = (answer: Response) =>
    Object.fromEntries(
      answer.headers
        .get('Content-Security-Policy')!
        .split('; ')
        .map((directive) => /^(\S+) (.*)$/.exec(directive)!.slice(1) as [string, string]),
    )

  it.each([
    '/',
    '/login',
    '/account',
    '/about',
    '/search?q=galaxy',
    '/c/phones',
    '/p/samsung-galaxy-a56',
    '/admin',
    '/nothing-here',
  ])('%s runs only scripts that we wrote, and talks only to us', async (path) => {
    const answer = await fetch(shop + path)

    const { 'script-src': scripts, ...others } = directivesOf(answer)
    const nonce = /^'self' 'nonce-([A-Za-z0-9+/]{22}==)'$/.exec(scripts!)?.[1]
    expect(nonce).toBeDefined()
    expect(others).toEqual({
      'default-src': "'self'",
      'style-src-attr': "'unsafe-inline'",
      'img-src': "'self' https://media.shop.test",
      'object-src': "'none'",
      'base-uri': "'none'",
      'form-action': "'self'",
      'frame-ancestors': "'none'",
    })

    const inline = [...(await answer.text()).matchAll(/<script(?![^>]* src=)([^>]*)>/g)]
    expect(inline.length).toBeGreaterThan(0)
    // No browser runs a block of this type. It is data for search engines.
    const programs = inline.filter(([, attributes]) => attributes !== ' type="application/ld+json"')
    for (const [, attributes] of programs) expect(attributes).toContain(`nonce="${nonce}"`)
  })

  // Somebody on a slow connection can press the button before our script runs. The browser then sends the
  // form by itself, and without "post" it writes every field into the address.
  it.each(['/register', '/verify-email', '/reset-password'])(
    '%s never writes a password into the address',
    async (path) => {
      const html = await (await fetch(shop + path)).text()
      const forms = (html.match(/<form[^>]*>/g) ?? []).filter((form) => !form.includes('"search"'))
      expect(forms).toHaveLength(1)
      expect(forms[0]).toContain('method="post"')

      const body = new URLSearchParams({ password: 'monsoon over Pune' })
      const answer = await fetch(shop + path, { method: 'POST', body })
      expect(answer.url).toBe(shop + path)
      expect(answer.status).toBe(200)
      expect(await answer.text()).not.toContain('monsoon')
    },
  )

  // W12 of #138
  it("lets Razorpay's script and window join the page that pays an order, and no other", async () => {
    const paying = directivesOf(await fetch(`${shop}/orders/PK2612-00043/pay`))

    expect(paying['script-src']).toMatch(
      /^'self' 'nonce-[A-Za-z0-9+/]{22}==' https:\/\/checkout\.razorpay\.com https:\/\/cdn\.razorpay\.com$/,
    )
    expect(paying['frame-src']).toBe('https://api.razorpay.com https://checkout.razorpay.com')
    expect(paying['connect-src']).toBe(
      "'self' https://api.razorpay.com https://lumberjack.razorpay.com",
    )
    // The logo is shown inside Razorpay's window, a page of Razorpay's, so ours may not show "data:" pictures (#378).
    expect(paying['img-src']).toBe("'self' https://media.shop.test https://cdn.razorpay.com")
    expect(paying['frame-ancestors']).toBe("'none'")
    // The page itself writes no script of Razorpay's: the shopper's browser loads it after the page started.
    expect(await (await fetch(`${shop}/orders/PK2612-00043/pay`)).text()).not.toContain(
      '<script src="https://checkout.razorpay.com',
    )
  })

  it('leads an order that does not wait for its payment from the page that pays it to its confirmation', async () => {
    const answer = await fetch(`${shop}/orders/PK2612-00042/pay`, { redirect: 'manual' })

    expect(answer.status).toBe(307)
    expect(answer.headers.get('Location')).toContain('/orders/PK2612-00042/confirmation')
  })

  it('shows pictures of the shop itself only, where those of products are a part of it', async () => {
    const onYourMachine = startWebsite('http://127.0.0.1:1', { MEDIA_ADDRESS: '/pictures' })
    onTestFinished(() => void onYourMachine.kill())

    const answer = await fetch(`${await addressOf(onYourMachine)}/about`)

    expect(directivesOf(answer)['img-src']).toBe("'self'")
  })

  it('marks our scripts with another number each time, whatever a visitor sends', async () => {
    const headers = { 'Content-Security-Policy': "script-src 'nonce-mine'" }
    const policies = [await fetch(shop), await fetch(shop, { headers })].map(
      (answer) => directivesOf(answer)['script-src'],
    )

    expect(new Set(policies).size).toBe(2)
    expect(policies.join()).not.toContain('mine')
  })

  it.each(['/', '/icon.svg', '/nothing-here'])('%s carries the other rules too', async (path) => {
    const { headers } = await fetch(shop + path)

    expect(headers.get('X-Content-Type-Options')).toBe('nosniff')
    expect(headers.get('Referrer-Policy')).toBe('strict-origin-when-cross-origin')
    expect(headers.get('Strict-Transport-Security')).toBe('max-age=2592000')
    expect(headers.has('X-Powered-By')).toBe(false)
  })
})

// An address with a changing part, such as /p/[slug], needs an example. So does a page that is nearly empty without one.
const EXAMPLES: Record<string, string> = {
  '/account/addresses/[id]': '/account/addresses/1',
  '/account/orders/[number]': '/account/orders/PK2612-00042',
  '/brands/[slug]': '/brands/samsung',
  '/c/[slug]': '/c/phones',
  '/orders/[number]/confirmation': '/orders/PK2612-00042/confirmation',
  '/orders/[number]/pay': '/orders/PK2612-00043/pay',
  '/compare': '/compare?product=a56&product=a17',
  '/p/[slug]': '/p/samsung-galaxy-a56',
}

/** Every page except admin, also one that somebody adds tomorrow. */
const PAGES_FOR_SHOPPERS = globSync('**/page.tsx', { cwd: 'src/app', exclude: ['admin/**'] })
  .map(
    (file) =>
      `/${file
        .split('/')
        .slice(0, -1)
        .filter((part) => !part.startsWith('('))
        .join('/')}`,
  )
  .map((address) => EXAMPLES[address] ?? address)

describe('the header and the footer', () => {
  const framed = async (path: string) => {
    const html = await (await fetch(shop + path)).text()
    // What the browser shows, without the copy for our script.
    const page = html.replace(/<script[^]*?<\/script>/g, '')
    return {
      headers: page.match(/<header/g)?.length ?? 0,
      footers: page.match(/<footer/g)?.length ?? 0,
      menu: page.includes('aria-label="All categories"'),
      // The button of the drawer, which knows no number yet: the server never reads the cookie of a cart.
      cart: /<button[^>]*aria-label="Cart"[^>]*command="show-modal"/.test(page),
    }
  }

  it.each([...PAGES_FOR_SHOPPERS, '/nothing-here'])('stand on %s once', async (path) => {
    expect(await framed(path)).toEqual({ headers: 1, footers: 1, menu: true, cart: true })
  })

  it('do not stand in the admin area, which has its own', async () => {
    expect(await framed('/admin')).toEqual({ headers: 1, footers: 0, menu: false, cart: false })
  })
})

describe('the size of the website', () => {
  // Most shoppers use a phone, and the first version sent them 775 KB in one piece.
  // React and Next.js alone take about 130 KB. The rest is for everything that we add.
  // Raising this number needs a dated decision of the owner.
  const LIMIT = 180

  it.each(PAGES_FOR_SHOPPERS)(`%s brings at most ${LIMIT} KB of scripts`, async (path) => {
    const page = await fetch(shop + path)
    expect(page.status).toBe(200)
    const html = await page.text()
    // "nomodule" scripts are for browsers from before 2018. All others never load them.
    const tags = [...html.matchAll(/<script[^>]* src="([^"]+)"[^>]*>/g)]
    const addresses = tags.filter(([tag]) => !/nomodule/i.test(tag)).map(([, address]) => address!)
    expect(addresses.length).toBeGreaterThan(0)

    const sizes = await Promise.all(
      [...new Set(addresses)].map(async (address) => {
        const script = await (await fetch(new URL(address, shop))).arrayBuffer()
        return gzipSync(new Uint8Array(script)).byteLength
      }),
    )

    const kilobytes = sizes.reduce((sum, size) => sum + size, 0) / 1024
    expect(kilobytes).toBeLessThanOrEqual(LIMIT)
  })

  /** Sentry fetches it from here, so that a report names our own lines and not the short ones (#178). */
  it('has a map to our own code next to each script', async () => {
    const html = await (await fetch(shop)).text()
    const [, address] = / src="([^"]+\/chunks\/[^"]+\.js)"/.exec(html)!

    const script = await (await fetch(new URL(address!, shop))).text()
    const [, name] = /\n\/\/# sourceMappingURL=(\S+\.map)\s*$/.exec(script)!
    const map = await fetch(new URL(name!, new URL(address!, shop)))

    expect(map.status).toBe(200)
    expect(await map.json()).toMatchObject({ version: 3 })
  })

  // The picture is about 4 KB, and the checkout is nearly full (#378).
  it("brings the logo for Razorpay's window to the page that pays, and to no page that leads there", async () => {
    const everyScriptOf = async (path: string) => {
      const html = await (await fetch(shop + path)).text()
      const addresses = [...html.matchAll(/<script[^>]* src="([^"]+)"[^>]*>/g)].map(([, a]) => a!)
      const scripts = await Promise.all(
        addresses.map(async (address) => (await fetch(new URL(address, shop))).text()),
      )
      return html + scripts.join('')
    }

    expect(await everyScriptOf('/orders/PK2612-00043/pay')).toContain(LOGO_FOR_RAZORPAY)
    for (const path of ['/checkout', '/account/orders/PK2612-00043']) {
      const page = await everyScriptOf(path)
      expect(page, path).toContain('<script')
      expect(page, path).not.toContain(LOGO_FOR_RAZORPAY)
    }
  })

  it('brings what the drawer of the cart shows only when somebody opens it', async () => {
    const html = await (await fetch(shop)).text()
    const addresses = [...html.matchAll(/<script[^>]* src="([^"]+)"[^>]*>/g)].map(([, a]) => a!)
    const scripts = await Promise.all(
      addresses.map(async (address) => (await fetch(new URL(address, shop))).text()),
    )
    const firstLoad = scripts.join('')

    // The count and the button come with every page.
    expect(firstLoad).toContain('Your cart opens here with JavaScript.')
    // The lines of the cart, its buttons and its sentences do not.
    for (const part of ['One fewer ', 'Quantity of ', 'Delivery is worked out at checkout.']) {
      expect(firstLoad).not.toContain(part)
    }
  })
})

describe('the look of the website', () => {
  it('brings its own fonts, so no visitor is sent to Google', async () => {
    const html = await (await fetch(shop)).text()
    const addresses = [...html.matchAll(/href="([^"]+\.css[^"]*)"/g)].map(([, path]) => shop + path)
    const styles = await Promise.all(addresses.map(async (a) => (await fetch(a)).text()))
    const css = styles.join('')

    expect(css).toMatch(/@font-face\s*\{[^}]*Inter/)
    expect(css).toMatch(/@font-face\s*\{[^}]*Space Grotesk/)
    expect(css).toMatch(/body\s*\{[^}]*font-family:\s*var\(--font-inter\)/)
    expect(html + css).not.toMatch(/fonts\.(googleapis|gstatic)\.com/)
  })

  // That each is the logo's drawing, logo-files.test.tsx checks.
  it("has the logo's icon, and one that iPhones can show", async () => {
    const html = await (await fetch(shop)).text()
    const addressOfIcon = (rel: string) => new RegExp(`rel="${rel}" href="([^"]+)"`).exec(html)![1]!

    expect(await (await fetch(shop + addressOfIcon('icon'))).text()).toBe(
      readFileSync('src/app/icon.svg', 'utf8'),
    )
    const forPhones = await fetch(shop + addressOfIcon('apple-touch-icon'))
    expect(forPhones.headers.get('content-type')).toBe('image/png')
    const picture = readPng(new Uint8Array(await forPhones.arrayBuffer()))
    expect([picture.width, picture.height]).toEqual([180, 180])
  })

  it('has light colours only', async () => {
    const html = await (await fetch(shop)).text()

    expect(/<html[^>]*class="([^"]*)"/.exec(html)?.[1]?.split(' ')).not.toContain('dark')
  })
})

describe('a page that asks the API', () => {
  it('asks on behalf of the visitor who opened it', async () => {
    received = []

    const html = await (await fetch(`${shop}/account`, { headers: { Cookie: 'a=1' } })).text()

    expect(html).toContain('priya@example.com')
    // Both at the same time, so in either order.
    const asked = received.filter(({ call }) => call !== '/api/v1/categories')
    expect(asked.map(({ call }) => call).sort()).toEqual(['/api/v1/me', '/api/v1/me/consents'])
    for (const { headers } of asked) {
      expect(headers).toEqual(
        expect.objectContaining({ cookie: 'a=1', 'x-request-id': expect.any(String) as string }),
      )
    }
  })

  it.each(['/account', '/account/security'])(
    'sends a visitor who is signed out from %s to the sign-in page, and back',
    async (page) => {
      const headers = { Cookie: 'session=old' }

      const answer = await fetch(shop + page, { headers, redirect: 'manual' })

      expect(answer.status).toBe(307)
      expect(answer.headers.get('location')).toBe(`/login?next=${encodeURIComponent(page)}`)
    },
  )

  it('shows the stock of each version as inventory counts it, and who changed it', async () => {
    received = []

    const product = await (await fetch(`${shop}/admin/products/1`)).text()
    const stock = await (await fetch(`${shop}/admin/products/1/versions/1/stock`)).text()

    expect(product).toContain('10 in the shop, 2 held for orders, 8 can be sold.')
    expect(stock).toContain('Bill 42 from Acme')
    expect(stock).toContain('21 December 2026 at 10:30 am, Ramesh Gupta')
    expect(stock).toContain('the shop, for an order')
    expect(stock).toContain('21 December 2026 at 11:30 am, Sunita Rao')
    expect(stock).toContain('+2 held')
    // The names of a whole page in one question.
    expect(received.filter(({ call }) => call.startsWith('/api/v1/admin/users'))).toHaveLength(1)
  })

  /** W9 and W10 of docs/design/test/issue-436-category-picture.md. */
  it('offers a picture and an icon to a category at the top, and to no other', async () => {
    received = []

    const top = await (await fetch(`${shop}/admin/categories/1`)).text()
    const inside = await (await fetch(`${shop}/admin/categories/2`)).text()

    expect(top).toContain('On the front page')
    expect(top).toMatch(/<input[^>]*name="icon" checked="" value="PHONE"/)
    expect(top).toContain('None, a parcel')
    expect(top).not.toContain('Only a category at the top has a picture and an icon.')
    expect(inside).toContain('Only a category at the top has a picture and an icon.')
    expect(inside).not.toContain('None, a parcel')
    const reads = received.filter(({ call }) => call === '/api/v1/admin/catalog/categories/1')
    expect(reads).toHaveLength(1)
  })

  it('leads through the history of a version page by page', async () => {
    received = []
    const page = `${shop}/admin/products/1/versions/1/stock`

    const newest = await (await fetch(page)).text()
    const older = await (await fetch(`${page}?older=m1`)).text()

    expect(newest).toContain('href="/admin/products/1/versions/1/stock?older=m1"')
    expect(newest).not.toContain('Newest changes')
    expect(older).toContain('>Older changes</h2>')
    expect(older).toContain('Found behind the shelf')
    expect(older).not.toContain('Bill 42 from Acme')
    expect(older).toContain('href="/admin/products/1/versions/1/stock"')
    // The last page leads to no older one.
    expect(older).not.toMatch(/href="[^"]*\?older=/)
    expect(received.map(({ call }) => call)).toContain(
      '/api/v1/admin/inventory/stock/1/movements?cursor=m1',
    )
  })

  it('lists the versions on sale that run low, each with a link to receive more', async () => {
    received = []

    const html = await (await fetch(`${shop}/admin/low-stock`)).text()

    expect(html).toContain('One version runs low.')
    expect(html).toContain('href="/admin/products/1/versions/2/stock"')
    expect(html).toContain('Galaxy A56 (Blue)')
    expect(html).toContain('3 in the shop, 2 held for orders')
    expect(html).not.toContain('Galaxy A56 (Black)')
    // The page's own calls, and the frame's (#424): who is signed in, the orders to pack and the reviews to check.
    expect(received.map(({ call }) => call).toSorted()).toEqual([
      '/api/v1/admin/catalog/skus/on-sale?size=100',
      '/api/v1/admin/inventory/low-stock-limit',
      '/api/v1/admin/inventory/stock?sku=1&sku=2',
      '/api/v1/admin/orders/summary',
      '/api/v1/admin/reviews?status=PENDING&size=1',
      '/api/v1/me',
    ])
  })

  it('shows the numbers of a normal day on the start of the admin area, each a link to its list', async () => {
    received = []

    const html = read(await (await fetch(`${shop}/admin`)).text())

    expect(html).toContain('href="/admin/orders?sort=OLDEST&status=CONFIRMED">3 orders to pack</a>')
    expect(html).toContain('2 of them are paid in cash: ₹60,096 to collect at the door.')
    expect(html).toContain(
      'href="/admin/orders?sort=OLDEST&status=PACKED">1 order packed, for the courier</a>',
    )
    expect(html).toContain(
      'href="/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=DELIVERED">1 delivered order whose cash has not come</a>',
    )
    expect(html).toContain('₹1,749 that the courier collected at the door.')
    expect(html).toContain('href="/admin/orders?from=2026-12-23&to=2026-12-23">2 orders</a>')
    expect(html).toContain('₹60,047')
    expect(html).toContain(
      'href="/admin/orders?from=2026-12-17&status=CONFIRMED&to=2026-12-23">Confirmed</a>',
    )
    expect(html).toContain('17 to 23 December 2026')
    expect(html).toContain('href="/admin/low-stock">1 version runs low</a>')
    // The reviews that wait (#161), in the words of the server.
    expect(html).toContain('href="/admin/reviews">1 review to check</a>')
    expect(html).toContain('The oldest waits since 26 December 2026.')
    // The frame around it (#424): the menu with the start page open, and the numbers that wait in its pills.
    expect(html).toMatch(
      /aria-current="page"[^>]*href="\/admin"|href="\/admin"[^>]*aria-current="page"/,
    )
    expect(html).toContain('aria-label="Orders, 3 to pack"')
    expect(html).toContain('aria-label="Reviews, 1 to check"')
    expect(html).toContain('Signed in as priya@example.com')
    // One call for the orders, for the page and the menu; one for who is signed in, for both; the stock asks as
    // /admin/low-stock does; one for the reviews.
    expect(received.map(({ call }) => call).toSorted()).toEqual([
      '/api/v1/admin/catalog/skus/on-sale?size=100',
      '/api/v1/admin/inventory/low-stock-limit',
      '/api/v1/admin/inventory/stock?sku=1&sku=2',
      '/api/v1/admin/orders/summary',
      '/api/v1/admin/reviews?status=PENDING&size=1',
      '/api/v1/me',
    ])
  })

  it('writes a time as people in India read it, and has a word for a browser without a name', async () => {
    const html = await (await fetch(`${shop}/account/security`)).text()

    expect(html).toContain('Unknown browser')
    expect(html).toContain('20 December 2026 at 3:05 pm')
  })

  it('says so when the API is gone, and shows nothing made up', async () => {
    api.closeAllConnections()
    await new Promise((closed) => api.close(closed))

    const html = await (await fetch(`${shop}/account`)).text()

    expect(read(html)).toContain(`${SHOP_NAME} is not available for a moment.`)
    expect(html).toMatch(/Reference: .*[0-9a-f-]{36}/)
    expect(html).not.toContain('signed in as')
    // The menu was kept.
    expect(html).toContain('aria-label="All categories"')

    // What everyone sees is kept, until a change is reported: never an old price.
    expect((await fetch(shop)).status).toBe(200)
    await fetch(`${shop}/internal/revalidate`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${SECRET}` },
      body: '{"tags":["home"]}',
    })
    const broken = await fetch(shop)
    expect(broken.status).toBe(500)
    expect(await broken.text()).not.toContain('Galaxy A56')
    // Without the menu, the other pages go on.
    const about = await fetch(`${shop}/about`)
    expect(about.status).toBe(200)
    expect(await about.text()).not.toContain('aria-label="All categories"')
    expect(broken.headers.get('Content-Security-Policy')).toContain("'nonce-")
  })
})

it.each([
  { API_INTERNAL_URL: '' },
  { API_INTERNAL_URL: 'api:8080' },
  { REVALIDATE_SECRET: '' },
  { REVALIDATE_SECRET: 'short' },
  { SITE_PUBLIC_URL: '' },
  { SITE_PUBLIC_URL: 'http://shop.test' },
  { SITE_PUBLIC_URL: 'https://shop.test/' },
  { MEDIA_ADDRESS: '' },
  { MEDIA_ADDRESS: 'http://media.shop.test' },
  { MEDIA_ADDRESS: "https://media.shop.test 'unsafe-inline'" },
  // W13 of #138
  { RAZORPAY_CHECKOUT: '' },
  { RAZORPAY_CHECKOUT: 'http://checkout.razorpay.com/v1/checkout.js' },
  { RAZORPAY_CHECKOUT: 'https://evil.example/v1/checkout.js' },
  { RAZORPAY_CHECKOUT: 'https://checkout.razorpay.com/v1/checkout.js https://evil.example' },
  { RAZORPAY_CHECKOUT: 'http://localhost:8444/v1/checkout.js' },
])('does not start with %j', async (wrong) => {
  const program = startWebsite('http://127.0.0.1:1', wrong)
  onTestFinished(() => void program.kill())
  let printed = ''
  program.stderr!.on('data', (part) => (printed += part))

  const [exitCode] = (await once(program, 'close')) as [number]

  expect(exitCode).toBe(1)
  expect(printed).toContain(`${Object.keys(wrong)[0]} is missing`)
})

/** A text of a page as people read it. Between a word and a value, React leaves a mark that nobody sees. */
const read = (html?: string) => html?.replaceAll('<!-- -->', '').replaceAll('&amp;', '&')

function startWebsite(apiAddress: string, settings = {}): ChildProcess {
  return spawn(process.execPath, [NEXT, 'start', '-H', '127.0.0.1', '-p', '0'], {
    env: { ...env, API_INTERNAL_URL: apiAddress, ...settings },
  })
}

/**
 * Next.js chooses a free port and prints it. We go on reading what it prints afterwards, because a program
 * that writes to somebody who has stopped reading is ended by the system.
 */
function addressOf(program: ChildProcess): Promise<string> {
  let printed = ''
  return new Promise((found, failed) => {
    program.stdout!.on('data', (part) => {
      printed += part
      const address = /http:\/\/127\.0\.0\.1:\d+/.exec(printed)
      if (address) found(address[0])
    })
    program.stdout!.on('end', () => failed(new Error(`the website did not start: ${printed}`)))
  })
}
