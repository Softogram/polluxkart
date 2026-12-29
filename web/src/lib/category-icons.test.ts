import { Package } from 'lucide-react'
import { expect, it } from 'vitest'
import { ICON_NAMES, ICONS, iconOf, PARCEL } from './category-icons'

// W8 of docs/design/test/issue-436-category-picture.md.

it('has the 24 icons of the design, in its order, each with a drawing and words of its own', () => {
  expect(ICON_NAMES).toEqual([
    'PHONE',
    'TABLET',
    'LAPTOP',
    'COMPUTER',
    'HEADPHONES',
    'SPEAKER',
    'TELEVISION',
    'CAMERA',
    'GAMING',
    'SMARTWATCH',
    'CHARGER',
    'POWER_BANK',
    'CABLE',
    'STORAGE',
    'NETWORKING',
    'PRINTER',
    'KEYBOARD',
    'SMART_HOME',
    'SECURITY_CAMERA',
    'KITCHEN',
    'REFRIGERATOR',
    'WASHING_MACHINE',
    'AIR_CONDITIONER',
    'FAN',
  ])
  const all = Object.values(ICONS)
  expect(new Set(all.map(({ Drawing }) => Drawing)).size).toBe(24)
  expect(new Set(all.map(({ words }) => words)).size).toBe(24)
  expect(all.map(({ Drawing }) => Drawing)).not.toContain(PARCEL)
})

it('draws a parcel without an icon', () => {
  expect(PARCEL).toBe(Package)
  expect(iconOf(null)).toBe(Package)
  expect(iconOf(undefined)).toBe(Package)
  expect(iconOf('FAN')).toBe(ICONS.FAN.Drawing)
})
