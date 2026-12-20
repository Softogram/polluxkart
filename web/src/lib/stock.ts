import type { components } from '@/lib/api/schema'

type Schemas = components['schemas']

/** The numbers of one version of a product. */
export type StockNumbers = Schemas['StockAdminView']
/** One change in the history of a version. */
export type StockLine = Schemas['StockAdminLine']
export type Cause = Schemas['StockAdminAdjustment']['cause']

/** What an admin chooses as the reason of an adjustment, in the words of the shop. */
export const CAUSES: Record<Cause, string> = {
  DAMAGED: 'Damaged',
  LOST: 'Lost',
  COUNT_CORRECTION: 'Counting correction',
  OTHER: 'Other, said in the note',
}

/** Damage and loss only take units away. */
export const causesFor = (takingAway: boolean): Cause[] =>
  takingAway ? ['DAMAGED', 'LOST', 'COUNT_CORRECTION', 'OTHER'] : ['COUNT_CORRECTION', 'OTHER']

const REASONS: Record<StockLine['reason'], string> = {
  RECEIPT: 'Received',
  ADJUSTMENT: 'Adjusted',
  RESERVE: 'Held for an order',
  RELEASE: 'No longer held for an order',
  SALE: 'Sent to the shopper',
  RETURN: 'Returned by the shopper',
  RTO: 'Returned by the courier',
}

/** Such as "Received", or "Adjusted: damaged". */
export function whatHappened({ reason, cause }: Pick<StockLine, 'reason' | 'cause'>): string {
  return cause ? `${REASONS[reason]}: ${CAUSES[cause].toLowerCase()}` : REASONS[reason]
}

/** Such as "+10" or "−2", with the sign that screen readers read as "minus". */
export const signed = (units: number): string =>
  units > 0 ? `+${units}` : units < 0 ? `\u2212${-units}` : '0'

/** Such as "1 unit" or "10 units". */
export const inUnits = (units: number): string => (units === 1 ? '1 unit' : `${units} units`)

/** Such as "10", or "10, 2 held" when orders hold some of them. */
export function afterIt({ onHandAfter, reservedAfter }: StockLine): string {
  return reservedAfter === 0 ? String(onHandAfter) : `${onHandAfter}, ${reservedAfter} held`
}
