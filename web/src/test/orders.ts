import type { ShownOrder } from '@/lib/orders'

/** An order paid in cash inside Uttar Pradesh, the shop's state: a phone twice and a case, with a fee for cash. */
export const SHOWN: ShownOrder = {
  number: 'PK2612-00042',
  placedAt: '2026-12-22T18:45:00Z',
  status: 'CONFIRMED',
  paymentMethod: 'CASH_ON_DELIVERY',
  lines: [
    {
      name: 'Galaxy A56',
      brand: 'Samsung',
      choices: 'Black, 128 GB',
      picture: {
        files: [{ address: 'https://media.polluxkart.com/a-320.jpg', width: 320, height: 240 }],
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
}

/** The same order paid online, waiting for its payment, with a coupon and a delivery fee, to another state. */
export const WAITING: ShownOrder = {
  ...SHOWN,
  number: 'PK2612-00043',
  status: 'PENDING_PAYMENT',
  paymentMethod: 'ONLINE',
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
