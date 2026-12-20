import type { components } from './api/schema'

export type Category = components['schemas']['CategoryAdminView']
export type SpecField = components['schemas']['CategoryAdminFieldView']
export type SpecKind = SpecField['kind']

export const KINDS: Record<SpecKind, string> = {
  CHOICE: 'One of a list, such as a colour',
  NUMBER: 'A number, such as 6.1 inches',
  YES_NO: 'Yes or no',
  TEXT: 'A text of any kind',
}

/** 1800 is 18, and 25 is 0.25. */
export const percentOf = (bps: number | null): string => (bps === null ? '' : String(bps / 100))

/** The other way round. An empty field is no rate, and the form has checked the rest. */
export const bpsOf = (percent: string): number | null =>
  percent.trim() === '' ? null : Math.round(Number(percent) * 100)

/** Each category at the top, with those that stand in it. */
export function asTree(categories: Category[]): { top: Category; inside: Category[] }[] {
  return categories
    .filter(({ parent }) => parent === null)
    .map((top) => ({ top, inside: categories.filter(({ parent }) => parent === top.id) }))
}

/** What a specification says about itself in a list, such as "A number in GB". */
export function aboutField({ kind, unit, choices }: SpecField): string {
  if (kind === 'CHOICE') return choices.join(', ')
  if (kind === 'NUMBER') return unit ? `A number in ${unit}` : 'A number'
  return KINDS[kind]
}
