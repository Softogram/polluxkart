import type { Cart, CartLine } from '@/lib/cart'

/** Made up, like everything here. Every amount is what the API would have worked out. */
export const BLACK: CartLine = {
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
  onSale: true,
  pricePaise: 2999900,
  mrpPaise: 3499900,
  discountPercent: 14,
  amountPaise: 5999800,
  priceChange: null,
  priceSeenPaise: null,
  stock: 'IN_STOCK',
}

export const CASE: CartLine = {
  ...BLACK,
  sku: 'v-case',
  slug: 'spigen-clear-case',
  name: 'Clear Case',
  brand: 'Spigen',
  choices: '',
  options: {},
  picture: null,
  quantity: 1,
  pricePaise: 99900,
  mrpPaise: 99900,
  discountPercent: 0,
  amountPaise: 99900,
}

/** Of a product that is not sold any more. */
export const GONE: CartLine = {
  ...CASE,
  sku: 'v-gone',
  slug: 'samsung-galaxy-a17',
  name: 'Galaxy A17',
  brand: 'Samsung',
  onSale: false,
  pricePaise: null,
  mrpPaise: null,
  discountPercent: null,
  amountPaise: null,
  stock: null,
}

/** The sums are made up too, and on purpose not those of the lines, so a page that adds itself is seen. */
export const cartOf = (
  lines: CartLine[],
  units = 3,
  subtotalPaise = 6099700,
  leftOut = 0,
): Cart => ({
  lines,
  units,
  subtotalPaise,
  leftOut,
})
