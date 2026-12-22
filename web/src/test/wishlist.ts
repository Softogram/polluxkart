import type { components } from '@/lib/api/schema'

type Wish = components['schemas']['WishlistItem']
type Wishlist = components['schemas']['WishlistView']

/** Made up, like everything here. A phone with two versions on sale. */
export const A56: Wish = {
  product: '0190a1b2-0000-7000-8000-00000000a560',
  slug: 'samsung-galaxy-a56',
  name: 'Galaxy A56',
  brand: 'Samsung',
  picture: {
    files: [{ address: 'https://media.polluxkart.com/a-320.jpg', width: 320, height: 240 }],
    alt: 'Galaxy A56 from the front',
  },
  onSale: true,
  pricePaise: 2999900,
  mrpPaise: 3499900,
  discountPercent: 14,
  severalPrices: true,
  onlyVersion: null,
}

/** A cover with one version, which can go into the cart from the wishlist. */
export const CASE: Wish = {
  product: '0190a1b2-0000-7000-8000-00000000c45e',
  slug: 'spigen-clear-case',
  name: 'Clear Case',
  brand: 'Spigen',
  picture: null,
  onSale: true,
  pricePaise: 49900,
  mrpPaise: 49900,
  discountPercent: 0,
  severalPrices: false,
  onlyVersion: '0190a1b2-0000-7000-8000-0000000c45e1',
}

/** It was on sale once, and is not any more: no price, nothing to buy. */
export const OLD: Wish = {
  product: '0190a1b2-0000-7000-8000-000000000a17',
  slug: 'samsung-galaxy-a17',
  name: 'Galaxy A17',
  brand: 'Samsung',
  picture: null,
  onSale: false,
  pricePaise: null,
  mrpPaise: null,
  discountPercent: null,
  severalPrices: false,
  onlyVersion: null,
}

export const wishlistOf = (items: Wish[]): Wishlist => ({ items })
