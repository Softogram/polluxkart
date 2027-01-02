import type { ListedOrder, OrderList, ShownOrder } from '@/lib/orders'

/** An order paid in cash inside Uttar Pradesh, the shop's state: a phone twice and a case, with a fee for cash. */
export const SHOWN: ShownOrder = {
  number: 'PK2612-00042',
  placedAt: '2026-12-22T18:45:00Z',
  status: 'CONFIRMED',
  paymentMethod: 'CASH_ON_DELIVERY',
  paymentStatus: 'COD_PENDING',
  lines: [
    {
      name: 'Galaxy A56',
      brand: 'Samsung',
      choices: 'Black, 128 GB',
      picture: {
        files: [{ address: 'https://media.shop.test/a-320.jpg', width: 320, height: 240 }],
        alt: 'Galaxy A56 from the front',
      },
      quantity: 2,
      unitPricePaise: 2999900,
      amountPaise: 5999800,
    },
    {
      name: 'Clear Case',
      brand: 'Spigen',
      choices: '',
      picture: null,
      quantity: 1,
      unitPricePaise: 99950,
      amountPaise: 99950,
    },
  ],
  units: 3,
  goodsPaise: 6099750,
  discountPaise: 0,
  deliveryFeePaise: 0,
  cashFeePaise: 4900,
  totalPaise: 6104650,
  supply: 'WITHIN_STATE',
  cgstPaise: 465323,
  sgstPaise: 465322,
  igstPaise: 0,
  deliverTo: {
    name: 'Priya Sharma',
    phone: '9876543210',
    line1: 'Flat 4B, Lotus Apartments',
    line2: 'Hazratganj',
    landmark: null,
    city: 'Lucknow',
    state: 'UTTAR_PRADESH',
    pincode: '226001',
    district: 'Lucknow',
  },
  fewestDays: 2,
  mostDays: 4,
  history: [{ from: null, to: 'CONFIRMED', at: '2026-12-22T18:45:00Z' }],
  payNow: 'NOT_WAITING',
  payBefore: null,
  cancellable: true,
  invoiceNumber: null,
  creditNoteNumber: null,
  shipment: null,
  returnLastDay: null,
}

/** The same order paid online, waiting for its payment, with a coupon and a delivery fee, to another state. */
export const WAITING: ShownOrder = {
  ...SHOWN,
  number: 'PK2612-00043',
  status: 'PENDING_PAYMENT',
  paymentMethod: 'ONLINE',
  paymentStatus: 'AWAITING',
  history: [{ from: null, to: 'PENDING_PAYMENT', at: '2026-12-22T18:45:00Z' }],
  // 25 minutes after it was placed: 12:40 am in India on the 23rd.
  payNow: 'YES',
  payBefore: '2026-12-22T19:10:00Z',
  discountPaise: 100000,
  deliveryFeePaise: 5000,
  cashFeePaise: 0,
  totalPaise: 6004750,
  supply: 'BETWEEN_STATES',
  cgstPaise: 0,
  sgstPaise: 0,
  igstPaise: 915980,
  deliverTo: { ...SHOWN.deliverTo, city: 'Kochi', state: 'KERALA', pincode: '682001' },
}

/** The same cash order on its way: packed on the 24th and shipped on the 25th, days in India. */
export const SHIPPED: ShownOrder = {
  ...SHOWN,
  status: 'SHIPPED',
  cancellable: false,
  invoiceNumber: 'PK/26-27/000123',
  history: [
    ...SHOWN.history,
    { from: 'CONFIRMED', to: 'PACKED', at: '2026-12-24T04:00:00Z' },
    { from: 'PACKED', to: 'SHIPPED', at: '2026-12-25T06:30:00Z' },
  ],
  shipment: {
    courier: 'Swift Couriers',
    trackingNumber: 'AWB 123',
    trackingLink: 'https://courier.example/track/AWB%20123',
    shippedAt: '2026-12-25T06:30:00Z',
  },
}

/** The same order after it came back to the shop, with the credit note that took its invoice back. */
export const TAKEN_BACK: ShownOrder = { ...SHIPPED, creditNoteNumber: 'CN/26-27/000012' }

/**
 * The same order delivered, returned and accepted with a replacement (#403), whose replacement is on its way with a
 * delivery challan under the same invoice, in a parcel of its own (#435).
 */
export const REPLACING: ShownOrder = {
  ...SHIPPED,
  status: 'REPLACEMENT_SHIPPED',
  paymentStatus: 'COD_COLLECTED',
  history: [
    ...SHIPPED.history,
    { from: 'SHIPPED', to: 'DELIVERED', at: '2026-12-26T06:30:00Z', deliveredOn: '2026-12-26' },
    { from: 'DELIVERED', to: 'RETURN_REQUESTED', at: '2026-12-27T06:30:00Z' },
    { from: 'RETURN_REQUESTED', to: 'REPLACEMENT_DUE', at: '2026-12-28T06:30:00Z' },
    { from: 'REPLACEMENT_DUE', to: 'REPLACEMENT_SHIPPED', at: '2026-12-29T06:30:00Z' },
  ],
  challanNumber: 'DC/26-27/000001',
  replacementShipment: {
    courier: 'Town Post',
    trackingNumber: 'TP-43',
    trackingLink: 'https://post.example/track/TP-43',
    shippedAt: '2026-12-29T06:30:00Z',
  },
}

/** SHOWN as the list of orders shows it. */
export const LISTED: ListedOrder = {
  number: SHOWN.number,
  placedAt: SHOWN.placedAt,
  status: SHOWN.status,
  units: SHOWN.units,
  totalPaise: SHOWN.totalPaise,
  lines: SHOWN.lines.length,
  first: {
    name: 'Galaxy A56',
    brand: 'Samsung',
    choices: 'Black, 128 GB',
    picture: SHOWN.lines[0]!.picture ?? null,
  },
}

/** A page of the list with SHOWN, and an older order of one line that waits for its payment. */
export const LIST: OrderList = {
  items: [
    LISTED,
    {
      number: 'PK2612-00041',
      placedAt: '2026-12-20T05:00:00Z',
      status: 'PENDING_PAYMENT',
      units: 1,
      totalPaise: 99950,
      lines: 1,
      first: { name: 'Clear Case', brand: 'Spigen', choices: '', picture: null },
    },
  ],
  page: 1,
  size: 10,
  totalItems: 2,
  totalPages: 1,
}
