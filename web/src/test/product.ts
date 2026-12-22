import type { ShownProduct } from '@/lib/product-page'

const files = (name: string) => {
  const address = (size: string) => `https://media.polluxkart.com/${name}-${size}.jpg`
  return {
    files: [
      { address: address('320'), width: 320, height: 240 },
      { address: address('1280'), width: 1280, height: 960 },
    ],
    preview: { address: address('preview'), width: 1200, height: 630 },
  }
}

/** The ids of its versions, which inventory knows them by. */
export const [BLACK_128, GREEN_256, BLACK_256] = [
  '0b1ac0de-0000-4000-8000-000000000128',
  '06ee0000-0000-4000-8000-000000000256',
  '0b1ac0de-0000-4000-8000-000000000256',
] as const

/** In two colours and two sizes, but nobody can buy the green one with 128 GB. The cheapest comes first. */
export const GALAXY: ShownProduct = {
  id: '0190a1b2-0000-7000-8000-00000000a560',
  slug: 'samsung-galaxy-a56',
  name: 'Galaxy A56',
  brand: { slug: 'samsung', name: 'Samsung' },
  categories: [
    { slug: 'electronics', name: 'Electronics' },
    { slug: 'phones', name: 'Phones' },
  ],
  modelNumber: 'SM-A566B',
  description: 'A bright display.\n\n- 5G',
  warrantyMonths: 12,
  pieces: 1,
  countryOfOrigin: 'IN',
  maker: 'Acme Electronics, Pune 411001',
  options: [
    { key: 'colour', label: 'Colour', values: ['Black', 'Green, matte'] },
    { key: 'storage', label: 'Storage', values: ['128 GB', '256 GB'] },
  ],
  versions: [
    {
      id: BLACK_128,
      options: { colour: 'Black', storage: '128 GB' },
      pricePaise: 2999900,
      mrpPaise: 3499900,
      discountPercent: 14,
    },
    {
      id: GREEN_256,
      options: { colour: 'Green, matte', storage: '256 GB' },
      pricePaise: 3199950,
      mrpPaise: 3499900,
      discountPercent: 8,
    },
    {
      id: BLACK_256,
      options: { colour: 'Black', storage: '256 GB' },
      pricePaise: 3299900,
      mrpPaise: 3299900,
      discountPercent: 0,
    },
  ],
  pictures: [
    { ...files('box'), alt: 'The box', key: null, value: null },
    { ...files('green'), alt: 'In green', key: 'colour', value: 'Green, matte' },
    { ...files('black'), alt: 'In black', key: 'colour', value: 'Black' },
  ],
  specifications: [
    { group: 'Display', label: 'Size', kind: 'NUMBER', unit: 'inches', value: '6.7' },
    { group: 'General', label: '5G', kind: 'YES_NO', unit: null, value: 'false' },
    { group: 'Display', label: 'Panel', kind: 'CHOICE', unit: null, value: null },
  ],
}
