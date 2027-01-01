import { STATES } from './address'
import { ApiError, type FieldError } from './api/errors'
import { explain, explainCode, mistakesIn, sortMistakes, type Mistakes } from './api/explain'
import type { components } from './api/schema'
import { daysOf, isPincode, MOST_DAYS, type Rule, type State } from './delivery'
import { countOf as count } from './counts'

type Schemas = components['schemas']

/** The list of areas, with the version of its order. */
export type Overview = Schemas['DeliveryAreaOverview']
/** One area of the list, without its parts. */
export type Listed = Schemas['DeliveryAreaListed']
/** One area with its parts, and the pincodes it answers for. */
export type Detail = Schemas['DeliveryAreaDetail']
/** What an admin sends to add or change an area. */
export type AreaForm = Schemas['DeliveryAreaForm']
/** What a change would move, before it is saved. */
export type Preview = Schemas['DeliveryAreaPreview']
/** Which area answers for a pincode, and why. */
export type Check = Schemas['DeliveryAreaCheck']
/** The states and their districts as the directory has them. */
export type StatePlaces = Schemas['DeliveryAreaStatePlaces']
export type Place = NonNullable<AreaForm['place']>

/** The limits that the API keeps (`AreaParts` in `api/inventory`). */
export const MOST_PINCODES = 20_000
export const MOST_DISTRICTS = 1_000
export const MOST_CIRCLES = 20
export const LONGEST_NAME = 60
export const SMALLEST_KM = 1
export const LARGEST_KM = 500

/** India lies between these, north and east, and so does every point that the API takes. */
const INDIA = { south: 6, north: 38, west: 68, east: 98 }

/** "a, b and c". */
function inWords(parts: readonly string[]): string {
  if (parts.length <= 1) return parts.join('')
  return `${parts.slice(0, -1).join(', ')} and ${parts.at(-1)}`
}

/** Such as "2 states, 1 district, 14 pincodes and 1 circle". */
export function coversOf({ states, districts, pincodes, circles }: Listed['covers']): string {
  return inWords(
    [
      states > 0 && count(states, 'state'),
      districts > 0 && count(districts, 'district'),
      pincodes > 0 && count(pincodes, 'pincode'),
      circles > 0 && count(circles, 'circle'),
    ].filter((part): part is string => Boolean(part)),
  )
}

/** What "Everywhere else" promises, as a sentence. */
function restOf(rest: Pick<Listed, 'rule' | 'fewestDays' | 'mostDays'>): string {
  switch (rest.rule) {
    case 'IN_DAYS':
      return `Everywhere else promises ${daysOf(rest.fewestDays!, rest.mostDays!)}.`
    case 'NOT_DELIVERED':
      return 'Everywhere else is not delivered to.'
    case 'NOT_DECIDED':
      return 'Everywhere else is not decided yet.'
  }
}

/** Such as "3 areas promise days. 1 area is not delivered to. Everywhere else is not decided yet." */
export function summaryOf(areas: readonly Listed[]): string {
  const own = areas.filter((area) => !area.everywhereElse)
  const rest = areas.find((area) => area.everywhereElse)
  const having = (rule: Rule) => own.filter((area) => area.rule === rule).length
  const [inDays, notDelivered, notDecided] = [
    having('IN_DAYS'),
    having('NOT_DELIVERED'),
    having('NOT_DECIDED'),
  ]
  const is = (number: number) => (number === 1 ? 'is' : 'are')
  return [
    own.length === 0 && 'There is no area yet.',
    inDays > 0 && `${count(inDays, 'area')} ${inDays === 1 ? 'promises' : 'promise'} days.`,
    notDelivered > 0 && `${count(notDelivered, 'area')} ${is(notDelivered)} not delivered to.`,
    notDecided > 0 && `${count(notDecided, 'area')} ${is(notDecided)} not decided yet.`,
    rest && restOf(rest),
  ]
    .filter(Boolean)
    .join(' ')
}

/** Such as "6.2 km" or "15 km". Below a kilometre, in metres. */
export function kmOf(metres: number): string {
  if (metres < 999.5) return `${Math.round(metres)} m`
  return `${(metres / 1000).toLocaleString('en-IN', { maximumFractionDigits: 1 })} km`
}

/** Why an area answers for a pincode, after "because". */
export function becauseOf(check: Check): string {
  switch (check.because) {
    case 'PINCODE':
      return 'its list of pincodes names it'
    case 'DISTRICT':
      return `it covers the district ${check.district}`
    case 'STATE':
      return `it covers ${STATES[check.state!]}`
    case 'CIRCLE':
      return `the pincode is ${kmOf(check.metres!)} from the middle of its circle of ${kmOf(check.radiusMetres!)}`
    default:
      return 'no area covers it'
  }
}

/** A point as an admin pastes it from a map: "28.61, 77.21", or "28.61° N, 77.21° E". */
export interface Point {
  latitude: number
  longitude: number
}

const POINT =
  /^\s*(\d{1,2}(?:\.\d+)?)\s*°?\s*(?:N\b)?\s*[,;\s]\s*(\d{1,3}(?:\.\d+)?)\s*°?\s*(?:E\b)?\s*$/i

/** Six decimals, about ten centimetres, as the API keeps a point. */
const sixDecimals = (degrees: number) => Math.round(degrees * 1e6) / 1e6

/** The point, or null when the text is no point in India. */
export function pointOf(text: string): Point | null {
  const found = POINT.exec(text)
  if (!found) return null
  const [latitude, longitude] = [sixDecimals(Number(found[1])), sixDecimals(Number(found[2]))]
  const inIndia =
    latitude >= INDIA.south &&
    latitude <= INDIA.north &&
    longitude >= INDIA.west &&
    longitude <= INDIA.east
  return inIndia ? { latitude, longitude } : null
}

/** As a map app writes it, so that an admin can paste it back. */
export const pointText = ({ latitude, longitude }: Point): string => `${latitude}, ${longitude}`

/**
 * The pincodes of a pasted list, separated by spaces, commas, semicolons or new lines. Each counts once,
 * in the order of the list. What is no pincode comes back as wrong.
 */
export function pincodesOf(text: string): { pincodes: string[]; wrong: string[] } {
  const words = text.split(/[\s,;]+/).filter(Boolean)
  return {
    pincodes: [...new Set(words.filter(isPincode))],
    wrong: [...new Set(words.filter((word) => !isPincode(word)))],
  }
}

/** A radius as an admin types it, in kilometres with up to three decimals, in metres. Else null. */
export function metresOf(km: string): number | null {
  if (!/^\s*\d{1,3}(\.\d{1,3})?\s*$/.test(km)) return null
  const metres = Math.round(Number(km) * 1000)
  return metres >= SMALLEST_KM * 1000 && metres <= LARGEST_KM * 1000 ? metres : null
}

/** What an admin is typing, as the form keeps it. */
export interface Draft {
  name: string
  states: State[]
  districts: { state: State; name: string }[]
  /** The text as it was pasted. */
  pincodes: string
  circles: { point: string; km: string }[]
  rule: Rule
  fewestDays: string
  mostDays: string
  cashOnDelivery: boolean
}

/** The fields of the form, where a mistake can stand. A circle's fields are "circles.0.point". */
export type DraftField =
  | 'name'
  | 'pincodes'
  | `circles.${number}.point`
  | `circles.${number}.km`
  | 'fewestDays'
  | 'mostDays'
  | 'cashOnDelivery'

export const draftOf = (area?: Detail): Draft => ({
  name: area?.name ?? '',
  states: area?.parts.states.map((state) => state.state) ?? [],
  districts: area?.parts.districts.map(({ state, name }) => ({ state, name })) ?? [],
  pincodes: area?.parts.pincodes.join('\n') ?? '',
  circles:
    area?.parts.circles.map((circle) => ({
      point: pointText(circle),
      km: String(circle.radiusMetres / 1000),
    })) ?? [],
  rule: area?.rule ?? 'NOT_DECIDED',
  fewestDays: area?.fewestDays?.toString() ?? '',
  mostDays: area?.mostDays?.toString() ?? '',
  cashOnDelivery: area?.cashOnDelivery ?? false,
})

const DAYS = /^\s*([1-9]|[12][0-9]|30)\s*$/

/**
 * What the API takes, or what is wrong, in the same words as the API's mistakes. The API checks
 * everything again.
 */
export function formOf(
  draft: Draft,
  options: { everywhereElse?: boolean } = {},
): { form: AreaForm } | { mistakes: Mistakes<DraftField> } {
  const fields: Mistakes<DraftField>['fields'] = {}
  let form: string | null = null
  const name = draft.name.trim().replace(/\s+/g, ' ')
  if (!options.everywhereElse) {
    if (!name) fields.name = 'Please fill this in.'
    else if (name.length > LONGEST_NAME) fields.name = `A name has at most ${LONGEST_NAME} letters.`
  }

  const { pincodes, wrong } = pincodesOf(draft.pincodes)
  if (wrong.length > 0) {
    const shown = wrong.slice(0, 5).join(', ')
    fields.pincodes = `${wrong.length === 1 ? 'This is no pincode' : 'These are no pincodes'}: ${shown}${wrong.length > 5 ? ` and ${wrong.length - 5} more` : ''}. A pincode has six digits and does not begin with 0.`
  } else if (pincodes.length > MOST_PINCODES) {
    fields.pincodes = `An area names at most ${MOST_PINCODES.toLocaleString('en-IN')} pincodes.`
  }
  const circles = draft.circles.map((circle, at) => {
    const point = pointOf(circle.point)
    const radiusMetres = metresOf(circle.km)
    if (!point)
      fields[`circles.${at}.point`] =
        'Write the middle as two numbers, such as 28.61, 77.21, inside India.'
    if (radiusMetres === null)
      fields[`circles.${at}.km`] = `From ${SMALLEST_KM} to ${LARGEST_KM} km.`
    return { ...point!, radiusMetres: radiusMetres! }
  })
  const parts = {
    states: draft.states,
    districts: draft.districts,
    pincodes,
    circles,
  }
  const coversNothing =
    parts.states.length + parts.districts.length + parts.pincodes.length + circles.length === 0
  if (!options.everywhereElse && coversNothing) form = explainCode('area_covers_nothing')

  const isYes = draft.rule === 'IN_DAYS'
  let fewestDays, mostDays
  if (isYes) {
    if (!DAYS.test(draft.fewestDays)) fields.fewestDays = `From 1 to ${MOST_DAYS}.`
    if (!DAYS.test(draft.mostDays)) fields.mostDays = `From 1 to ${MOST_DAYS}.`
    ;[fewestDays, mostDays] = [Number(draft.fewestDays), Number(draft.mostDays)]
    if (!fields.fewestDays && !fields.mostDays && fewestDays > mostDays)
      fields.mostDays = explainCode('days_do_not_fit')
  }

  if (Object.keys(fields).length > 0 || form) return { mistakes: { fields, form } }
  return {
    form: {
      name: options.everywhereElse ? 'Everywhere else' : name,
      parts: options.everywhereElse
        ? { states: [], districts: [], pincodes: [], circles: [] }
        : parts,
      rule: draft.rule,
      fewestDays,
      mostDays,
      cashOnDelivery: isYes && draft.cashOnDelivery,
    },
  }
}

/** The API names a field as "parts.circles[0].latitude". The form has its own names. */
function fieldOf(path: string): DraftField | null {
  if (path === 'name' || path === 'fewestDays' || path === 'mostDays') return path
  if (path.startsWith('parts.pincodes')) return 'pincodes'
  const circle = /^parts\.circles\[(\d+)\]\.(\w+)$/.exec(path)
  if (circle) {
    return circle[2] === 'radiusMetres'
      ? `circles.${Number(circle[1])}.km`
      : `circles.${Number(circle[1])}.point`
  }
  return null
}

/** The mistakes that the API found, each at its field, and the rest above the form. */
export function mistakesOfArea(error: unknown, draft: Draft): Mistakes<DraftField> {
  if (!(error instanceof ApiError)) return { fields: {}, form: explain(error) }
  if (error.fieldErrors.length > 0) {
    const names: DraftField[] = [
      'name',
      'pincodes',
      'fewestDays',
      'mostDays',
      ...draft.circles.flatMap((_, at): DraftField[] => [
        `circles.${at}.point`,
        `circles.${at}.km`,
      ]),
    ]
    const found: FieldError[] = error.fieldErrors.map((problem) => ({
      ...problem,
      field: fieldOf(problem.field) ?? problem.field,
    }))
    return sortMistakes(found, names)
  }
  return mistakesIn(error, ['name', 'cashOnDelivery', 'mostDays'] as const)
}

/** Such as "41 pincodes move from Everywhere else to Delhi city: 110001, 110002 and 39 more." */
export function moveOf(move: Preview['moves'][number]): string {
  const more = move.pincodes - move.first.length
  const named =
    more > 0 ? `${move.first.join(', ')} and ${count(more, 'more', 'more')}` : inWords(move.first)
  return `${count(move.pincodes, 'pincode')} ${move.pincodes === 1 ? 'moves' : 'move'} from ${move.from} to ${move.to}: ${named}.`
}

/** What a preview says, each sentence on its own. */
export function previewOf(preview: Preview, name: string): string[] {
  const sentences = preview.moves.length === 0 ? ['No pincode moves.'] : preview.moves.map(moveOf)
  sentences.push(`${name} would answer for ${count(preview.answersFor, 'pincode')}.`)
  const unknown = preview.unknownPincodes
  if (unknown.length === 1) {
    sentences.push(
      `The directory does not have the pincode ${unknown[0]}. It answers nothing until an import brings it.`,
    )
  } else if (unknown.length > 1) {
    sentences.push(
      `The directory does not have ${unknown.length} of the pincodes: ${inWords(unknown)}. They answer nothing until an import brings them.`,
    )
  }
  if (preview.withoutPointCount > 0) {
    const named = preview.withoutPoint.map((place) => place.pincode)
    const more = preview.withoutPointCount - named.length
    sentences.push(
      `${count(preview.withoutPointCount, 'pincode')} in the districts that its circles reach ${preview.withoutPointCount === 1 ? 'has' : 'have'} no point, so no circle covers ${preview.withoutPointCount === 1 ? 'it' : 'them'}: ${named.join(', ')}${more > 0 ? ` and ${count(more, 'more', 'more')}` : ''}. Add ${preview.withoutPointCount === 1 ? 'it as a pincode' : 'them as pincodes'}.`,
    )
  }
  return sentences
}

/**
 * What shoppers of the area will read, as the admin types it (#428): the sentences of a pincode check, for one
 * place that the area answers for, or for "the district of their pincode" before it answers for any. Null while the
 * days are not two numbers from 1 to 30 yet, the fewest first.
 */
export function readsOf(
  promise: Pick<Draft, 'rule' | 'fewestDays' | 'mostDays' | 'cashOnDelivery'>,
  place: { district: string; state: State } | undefined,
): string | null {
  const where = place
    ? `${place.district}, ${STATES[place.state]}`
    : 'the district of their pincode'
  switch (promise.rule) {
    case 'NOT_DELIVERED':
      return `We do not deliver to ${where} yet. Try another address.`
    case 'NOT_DECIDED':
      return `We cannot say yet how long delivery to ${where} takes.`
    case 'IN_DAYS': {
      const [fewest, most] = [promise.fewestDays, promise.mostDays].map((days) =>
        DAYS.test(days) ? Number(days) : null,
      )
      if (fewest == null || most == null || fewest > most) return null
      const cash = promise.cashOnDelivery ? ' Cash on Delivery is available.' : ''
      return `Delivery to ${where} in ${daysOf(fewest, most)}.${cash}`
    }
  }
}

/** The four parts of what an area covers, in the order of the tiles. */
export const COVER_PARTS = ['states', 'districts', 'pincodes', 'circles'] as const
export type CoverPart = (typeof COVER_PARTS)[number]

/** How much of one part the admin chose, for its tile: "3 chosen", "14 typed", "None" or "2 circles". */
export function partCountOf(draft: Draft, part: CoverPart): string {
  switch (part) {
    case 'states':
      return `${draft.states.length} chosen`
    case 'districts':
      return `${draft.districts.length} chosen`
    case 'pincodes':
      return `${pincodesOf(draft.pincodes).pincodes.length.toLocaleString('en-IN')} typed`
    case 'circles':
      return draft.circles.length === 0 ? 'None' : count(draft.circles.length, 'circle')
  }
}

/** Whether the admin chose anything in the part, which then stands open when the page opens. */
export function hasPart(draft: Draft, part: CoverPart): boolean {
  switch (part) {
    case 'states':
      return draft.states.length > 0
    case 'districts':
      return draft.districts.length > 0
    case 'pincodes':
      return draft.pincodes.trim() !== ''
    case 'circles':
      return draft.circles.length > 0
  }
}

/** The part that a field with a mistake stands in, so that it opens before the field takes the focus. */
export const partOfField = (field: string): CoverPart | null =>
  field === 'pincodes' ? 'pincodes' : field.startsWith('circles.') ? 'circles' : null
