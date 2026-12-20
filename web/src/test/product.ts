import type { ShownProduct } from '@/lib/product-page'

const file = (name: string) => [
  { address: `https://media.polluxkart.com/${name}-320.jpg`, width: 320, height: 240 },
  { address: `https://media.polluxkart.com/${name}-1280.jpg`, width: 1280, height: 960 },
]

/** In two colours and two sizes, but nobody can buy the green one with 128 GB. The cheapest comes first. */
export const GALAXY: ShownProduct = {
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
      options: { colour: 'Black', storage: '128 GB' },
      pricePaise: 2999900,
      mrpPaise: 3499900,
      discountPercent: 14,
    },
    {
      options: { colour: 'Green, matte', storage: '256 GB' },
      pricePaise: 3199950,
      mrpPaise: 3499900,
      discountPercent: 8,
    },
    {
      options: { colour: 'Black', storage: '256 GB' },
      pricePaise: 3299900,
      mrpPaise: 3299900,
      discountPercent: 0,
    },
  ],
  pictures: [
    { files: file('box'), alt: 'The box', key: null, value: null },
    { files: file('green'), alt: 'In green', key: 'colour', value: 'Green, matte' },
    { files: file('black'), alt: 'In black', key: 'colour', value: 'Black' },
  ],
  specifications: [
    { group: 'Display', label: 'Size', kind: 'NUMBER', unit: 'inches', value: '6.7' },
    { group: 'General', label: '5G', kind: 'YES_NO', unit: null, value: 'false' },
    { group: 'Display', label: 'Panel', kind: 'CHOICE', unit: null, value: null },
  ],
}
