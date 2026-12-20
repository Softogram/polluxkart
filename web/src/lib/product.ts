import type { components } from './api/schema'
import { asTree, type Category, type SpecField, type SpecKind } from './category'

type Schemas = components['schemas']
export type Product = Schemas['ProductAdminView']
export type Sku = Schemas['ProductAdminSkuView']
export type SpecValue = Schemas['ProductAdminSpecView']

export const STATUS = {
  DRAFT: { text: 'Draft', badge: 'outline' },
  PUBLISHED: { text: 'On sale', badge: 'success' },
  ARCHIVED: { text: 'Not sold any more', badge: 'secondary' },
} as const satisfies Record<Product['status'], unknown>

/** What a product needs before shoppers may see it. */
export const NEEDS: Record<Product['missing'][number], string> = {
  HSN_CODE: 'its HSN code',
  GST_RATE: 'its GST rate',
  COUNTRY_OF_ORIGIN: 'the country where it was made',
  MAKER: 'the manufacturer or importer',
  VERSION: 'a version with a price',
  PICTURE: 'a picture',
}

/** What makes this version different from the others, such as "Black, 128 GB". */
export function choicesOf(sku: Sku, fields: SpecField[]): string {
  return fields.flatMap(({ id }) => sku.options[id] ?? []).join(', ')
}

/** What a shopper reads, such as "6.7 inches". */
export function textOf(value: SpecValue, unit: string | null): string {
  if (value.yesNo != null) return value.yesNo ? 'Yes' : 'No'
  if (value.number != null) return unit ? `${value.number} ${unit}` : String(value.number)
  return value.text ?? ''
}

/** The same for a value as it stands in the address of a list, such as "6.7" or "true". */
export function choiceInWords(
  { kind, unit }: { kind: SpecKind; unit?: string | null },
  value: string,
): string {
  if (kind === 'YES_NO') return value === 'true' ? 'Yes' : 'No'
  return unit ? `${value} ${unit}` : value
}

/** Such as "12 months". */
export const inMonths = (months: number): string => (months === 1 ? '1 month' : `${months} months`)

/** Such as "2 pieces". */
export const inPieces = (pieces: number): string => (pieces === 1 ? '1 piece' : `${pieces} pieces`)

/** For a list to choose from, such as "Audio / Earbuds". */
export function withPath(categories: Category[]): { id: string; path: string }[] {
  return asTree(categories).flatMap(({ top, inside }) => [
    { id: top.id, path: top.name },
    ...inside.map(({ id, name }) => ({ id, path: `${top.name} / ${name}` })),
  ])
}
