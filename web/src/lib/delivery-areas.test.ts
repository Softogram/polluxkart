import { expect, it } from 'vitest'
import { ApiError } from './api/errors'
import {
  becauseOf,
  coversOf,
  draftOf,
  formOf,
  hasPart,
  kmOf,
  LONGEST_NAME,
  metresOf,
  mistakesOfArea,
  MOST_PINCODES,
  moveOf,
  partCountOf,
  partOfField,
  pincodesOf,
  pointOf,
  previewOf,
  readsOf,
  summaryOf,
  type Check,
  type Detail,
  type Draft,
  type Listed,
} from './delivery-areas'

const listed = (name: string, changes: Partial<Listed> = {}): Listed => ({
  id: name,
  name,
  everywhereElse: false,
  rule: 'IN_DAYS',
  fewestDays: 2,
  mostDays: 4,
  cashOnDelivery: false,
  version: 0,
  covers: { states: 0, districts: 0, pincodes: 1, circles: 0 },
  answersFor: 1,
  coveredAbove: 0,
  ...changes,
})
const REST = listed('Everywhere else', {
  everywhereElse: true,
  rule: 'NOT_DECIDED',
  fewestDays: null,
  mostDays: null,
  covers: { states: 0, districts: 0, pincodes: 0, circles: 0 },
})

it('says what an area covers, and leaves out the kinds that it has none of', () => {
  expect(coversOf({ states: 2, districts: 1, pincodes: 14, circles: 1 })).toBe(
    '2 states, 1 district, 14 pincodes and 1 circle',
  )
  expect(coversOf({ states: 0, districts: 0, pincodes: 0, circles: 3 })).toBe('3 circles')
  expect(coversOf({ states: 1, districts: 0, pincodes: 20000, circles: 0 })).toBe(
    '1 state and 20,000 pincodes',
  )
})

it('counts the areas in a sentence, and ends with what Everywhere else says', () => {
  expect(summaryOf([REST])).toBe('There is no area yet. Everywhere else is not decided yet.')
  expect(
    summaryOf([
      listed('A'),
      listed('B'),
      listed('C', { rule: 'NOT_DELIVERED' }),
      listed('D'),
      { ...REST, rule: 'IN_DAYS', fewestDays: 5, mostDays: 7 },
    ]),
  ).toBe('3 areas promise days. 1 area is not delivered to. Everywhere else promises 5 to 7 days.')
  expect(
    summaryOf([
      listed('A'),
      listed('B', { rule: 'NOT_DECIDED' }),
      listed('C', { rule: 'NOT_DECIDED' }),
      { ...REST, rule: 'NOT_DELIVERED' },
    ]),
  ).toBe('1 area promises days. 2 areas are not decided yet. Everywhere else is not delivered to.')
})

it.each([
  [0, '0 m'],
  [640.4, '640 m'],
  [999.4, '999 m'],
  [999.6, '1 km'],
  [6200, '6.2 km'],
  [6249, '6.2 km'],
  [15000, '15 km'],
  [14999.6, '15 km'],
  [500000, '500 km'],
])('says %f metres as "%s"', (metres, expected) => {
  expect(kmOf(metres)).toBe(expected)
})

const check = (changes: Partial<Check>): Check => ({
  pincode: '999001',
  district: 'Northfield',
  state: 'UTTAR_PRADESH',
  latitude: 26.82,
  longitude: 80.92,
  area: '1',
  areaName: 'Lucknow city',
  because: 'PINCODE',
  metres: null,
  radiusMetres: null,
  outcome: 'IN_DAYS',
  fewestDays: 2,
  mostDays: 4,
  cashOnDelivery: false,
  alsoCoveredBy: [],
  ...changes,
})

it('says why an area answers for a pincode', () => {
  expect(becauseOf(check({ because: 'PINCODE' }))).toBe('its list of pincodes names it')
  expect(becauseOf(check({ because: 'DISTRICT' }))).toBe('it covers the district Northfield')
  expect(becauseOf(check({ because: 'STATE' }))).toBe('it covers Uttar Pradesh')
  expect(becauseOf(check({ because: 'CIRCLE', metres: 6200.4, radiusMetres: 15000 }))).toBe(
    'the pincode is 6.2 km from the middle of its circle of 15 km',
  )
  expect(becauseOf(check({ because: 'EVERYWHERE_ELSE' }))).toBe('no area covers it')
})

it.each([
  ['28.61, 77.21', { latitude: 28.61, longitude: 77.21 }],
  ['28.61,77.21', { latitude: 28.61, longitude: 77.21 }],
  ['  28.61 77.21  ', { latitude: 28.61, longitude: 77.21 }],
  ['28.61° N, 77.21° E', { latitude: 28.61, longitude: 77.21 }],
  ['28.61°N 77.21°E', { latitude: 28.61, longitude: 77.21 }],
  ['26.8123456, 80.9123454', { latitude: 26.812346, longitude: 80.912345 }],
  ['6, 68', { latitude: 6, longitude: 68 }],
  ['38, 98', { latitude: 38, longitude: 98 }],
])('reads "%s" as a point', (text, point) => {
  expect(pointOf(text)).toEqual(point)
})

it.each([
  '',
  '28.61',
  '77.21, 28.61',
  '5.99, 77',
  '38.01, 77',
  '28, 67.9',
  '28, 98.1',
  '-28.61, 77.21',
  '28.61 S, 77.21 W',
  '28.61, 77.21, 3',
  '28,61, 77,21',
  'Lucknow',
  '1e1, 77',
])('reads no point in India in "%s"', (text) => {
  expect(pointOf(text)).toBeNull()
})

it('takes pincodes separated in any of the usual ways, each once, and names what is none', () => {
  expect(pincodesOf('999001, 999002\n999003;999001  999004\t')).toEqual({
    pincodes: ['999001', '999002', '999003', '999004'],
    wrong: [],
  })
  expect(pincodesOf('999001 09999 99900 9990011 abc 09999')).toEqual({
    pincodes: ['999001'],
    wrong: ['09999', '99900', '9990011', 'abc'],
  })
  expect(pincodesOf('  \n ')).toEqual({ pincodes: [], wrong: [] })
})

it.each([
  ['15', 15000],
  ['1', 1000],
  ['500', 500000],
  ['2.5', 2500],
  [' 0.999 ', null],
  ['1.0005', null],
  ['500.001', null],
  ['0', null],
  ['', null],
  ['15 km', null],
  ['-5', null],
  ['1e2', null],
])('takes a radius of "%s" km as %s metres', (km, metres) => {
  expect(metresOf(km)).toBe(metres)
})

const draft = (changes: Partial<Draft> = {}): Draft => ({
  ...draftOf(),
  name: 'Lucknow city',
  pincodes: '999001',
  ...changes,
})

it('makes the form that the API takes, with a tidy name and only what is filled in', () => {
  expect(
    formOf(
      draft({
        name: '  Lucknow   city ',
        states: ['GOA'],
        districts: [{ state: 'UTTAR_PRADESH', name: 'Northfield' }],
        pincodes: '999001\n999002',
        circles: [{ point: '26.8, 80.9', km: '15' }],
        rule: 'IN_DAYS',
        fewestDays: ' 2',
        mostDays: '4 ',
        cashOnDelivery: true,
      }),
    ),
  ).toEqual({
    form: {
      name: 'Lucknow city',
      parts: {
        states: ['GOA'],
        districts: [{ state: 'UTTAR_PRADESH', name: 'Northfield' }],
        pincodes: ['999001', '999002'],
        circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 15000 }],
      },
      rule: 'IN_DAYS',
      fewestDays: 2,
      mostDays: 4,
      cashOnDelivery: true,
    },
  })
})

it('never sends days or Cash on Delivery where the shop does not deliver', () => {
  for (const rule of ['NOT_DELIVERED', 'NOT_DECIDED'] as const) {
    const made = formOf(draft({ rule, fewestDays: 'x', mostDays: '99', cashOnDelivery: true })) as {
      form: { fewestDays?: number; mostDays?: number; cashOnDelivery: boolean }
    }
    expect(made.form.fewestDays).toBeUndefined()
    expect(made.form.mostDays).toBeUndefined()
    expect(made.form.cashOnDelivery).toBe(false)
  }
})

const mistakesOf = (changes: Partial<Draft>) => {
  const made = formOf(draft(changes))
  if ('form' in made) throw new Error('no mistakes')
  return made.mistakes
}

it('finds each mistake at its field before anything is sent', () => {
  expect(mistakesOf({ name: '   ' }).fields.name).toBe('Please fill this in.')
  expect(mistakesOf({ name: 'x'.repeat(LONGEST_NAME + 1) }).fields.name).toBe(
    'A name has at most 60 letters.',
  )
  expect(formOf(draft({ name: 'x'.repeat(LONGEST_NAME) }))).toHaveProperty('form')
  expect(mistakesOf({ pincodes: '999001 09999' }).fields.pincodes).toBe(
    'This is no pincode: 09999. A pincode has six digits and does not begin with 0.',
  )
  expect(mistakesOf({ pincodes: 'a b c d e f g' }).fields.pincodes).toBe(
    'These are no pincodes: a, b, c, d, e and 2 more. A pincode has six digits and does not begin with 0.',
  )
  const many = Array.from({ length: MOST_PINCODES + 1 }, (_, at) => String(100000 + at))
  expect(mistakesOf({ pincodes: many.join('\n') }).fields.pincodes).toBe(
    'An area names at most 20,000 pincodes.',
  )
  expect(formOf(draft({ pincodes: many.slice(1).join('\n') }))).toHaveProperty('form')
  expect(
    mistakesOf({
      circles: [
        { point: '26.8, 80.9', km: '15' },
        { point: '51.5, -0.1', km: '0.5' },
      ],
    }).fields,
  ).toEqual({
    'circles.1.point': 'Write the middle as two numbers, such as 28.61, 77.21, inside India.',
    'circles.1.km': 'From 1 to 500 km.',
  })
  const days = { rule: 'IN_DAYS' } as const
  expect(mistakesOf({ ...days, fewestDays: '', mostDays: '31' }).fields).toEqual({
    fewestDays: 'From 1 to 30.',
    mostDays: 'From 1 to 30.',
  })
  expect(mistakesOf({ ...days, fewestDays: '5', mostDays: '4' }).fields).toEqual({
    mostDays:
      'Days are whole numbers from one to thirty, and the first is not more than the second.',
  })
})

it('says above the form that an area must cover something, but not for Everywhere else', () => {
  expect(mistakesOf({ pincodes: ' ' }).form).toBe(
    'An area covers at least one state, district, pincode or circle. Please choose what it covers.',
  )
  // Everywhere else covers what no area covers, and never sends parts of its own.
  expect(formOf(draft({ name: '', states: ['GOA'] }), { everywhereElse: true })).toEqual({
    form: {
      name: 'Everywhere else',
      parts: { states: [], districts: [], pincodes: [], circles: [] },
      rule: 'NOT_DECIDED',
      fewestDays: undefined,
      mostDays: undefined,
      cashOnDelivery: false,
    },
  })
})

const AREA: Detail = {
  id: '1',
  name: 'Lucknow city',
  everywhereElse: false,
  rule: 'IN_DAYS',
  fewestDays: 1,
  mostDays: 2,
  cashOnDelivery: true,
  version: 3,
  parts: {
    states: [{ state: 'GOA', pincodes: 2 }],
    districts: [{ state: 'UTTAR_PRADESH', name: 'Northfield', pincodes: 4 }],
    pincodes: ['999001', '999002'],
    circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 2500, pincodes: 1 }],
  },
  answersFor: 9,
  answered: [],
  unknownPincodes: [],
}

it('fills the form with what the area has, and sends back the same', () => {
  const filled = draftOf(AREA)

  expect(filled).toEqual({
    name: 'Lucknow city',
    states: ['GOA'],
    districts: [{ state: 'UTTAR_PRADESH', name: 'Northfield' }],
    pincodes: '999001\n999002',
    circles: [{ point: '26.8, 80.9', km: '2.5' }],
    rule: 'IN_DAYS',
    fewestDays: '1',
    mostDays: '2',
    cashOnDelivery: true,
  })
  expect(formOf(filled)).toEqual({
    form: {
      name: 'Lucknow city',
      parts: {
        states: ['GOA'],
        districts: [{ state: 'UTTAR_PRADESH', name: 'Northfield' }],
        pincodes: ['999001', '999002'],
        circles: [{ latitude: 26.8, longitude: 80.9, radiusMetres: 2500 }],
      },
      rule: 'IN_DAYS',
      fewestDays: 1,
      mostDays: 2,
      cashOnDelivery: true,
    },
  })
})

const refused = (code: string, fieldErrors: { field: string; code: string }[] = []) =>
  new ApiError({ code, status: 400, requestId: 'r', fieldErrors } as ConstructorParameters<
    typeof ApiError
  >[0])

it('puts the mistakes that the API found at the fields of the form', () => {
  const withCircles = draft({
    circles: [
      { point: '', km: '' },
      { point: '', km: '' },
    ],
  })

  expect(
    mistakesOfArea(
      refused('validation_failed', [
        { field: 'parts.circles[1].latitude', code: 'out_of_range' },
        { field: 'parts.circles[1].radiusMetres', code: 'out_of_range' },
        { field: 'parts.pincodes[3]', code: 'invalid_format' },
        { field: 'name', code: 'invalid_length' },
      ]),
      withCircles,
    ),
  ).toEqual({
    fields: {
      'circles.1.point': 'This is too small or too large.',
      'circles.1.km': 'This is too small or too large.',
      pincodes: 'This does not look right. Please check it.',
      name: 'This is too short or too long.',
    },
    form: null,
  })
  expect(
    mistakesOfArea(
      refused('validation_failed', [{ field: 'parts.states[40]', code: 'invalid' }]),
      withCircles,
    ).form,
  ).toBe('Something else in this form was not accepted. Please check it and try again.')
  expect(mistakesOfArea(refused('area_name_taken'), withCircles)).toEqual({
    fields: {
      name: 'There is a delivery area with this name already. Please choose another name.',
    },
    form: null,
  })
  expect(mistakesOfArea(refused('cash_needs_delivery'), withCircles).fields).toHaveProperty(
    'cashOnDelivery',
  )
  expect(mistakesOfArea(refused('days_do_not_fit'), withCircles).fields).toHaveProperty('mostDays')
  expect(mistakesOfArea(refused('concurrent_update'), withCircles)).toEqual({
    fields: {},
    form: 'Somebody changed this at the same time. Please load the page again and repeat your change.',
  })
  expect(mistakesOfArea(new Error('broken'), withCircles).form).toMatch(/^Something went wrong/)
})

it('says what moves, naming the first pincodes of each move', () => {
  expect(
    moveOf({
      from: 'Everywhere else',
      to: 'Lucknow city',
      pincodes: 41,
      first: ['999001', '999002'],
    }),
  ).toBe('41 pincodes move from Everywhere else to Lucknow city: 999001, 999002 and 39 more.')
  expect(moveOf({ from: 'A', to: 'B', pincodes: 1, first: ['999001'] })).toBe(
    '1 pincode moves from A to B: 999001.',
  )
  expect(moveOf({ from: 'A', to: 'B', pincodes: 3, first: ['999001', '999002', '999003'] })).toBe(
    '3 pincodes move from A to B: 999001, 999002 and 999003.',
  )
})

it('says all that a preview found, each in a sentence of its own', () => {
  const place = { district: 'Northfield', state: 'UTTAR_PRADESH' } as const
  expect(
    previewOf(
      {
        moves: [
          { from: 'Everywhere else', to: 'Lucknow city', pincodes: 2, first: ['999001', '999002'] },
        ],
        answersFor: 2,
        unknownPincodes: ['999990', '999991'],
        withoutPointCount: 25,
        withoutPoint: [
          { pincode: '999003', ...place },
          { pincode: '999004', ...place },
        ],
      },
      'Lucknow city',
    ),
  ).toEqual([
    '2 pincodes move from Everywhere else to Lucknow city: 999001 and 999002.',
    'Lucknow city would answer for 2 pincodes.',
    'The directory does not have 2 of the pincodes: 999990 and 999991. They answer nothing until an import brings them.',
    '25 pincodes in the districts that its circles reach have no point, so no circle covers them: 999003, 999004 and 23 more. Add them as pincodes.',
  ])
  expect(
    previewOf(
      {
        moves: [],
        answersFor: 1,
        unknownPincodes: ['999990'],
        withoutPointCount: 1,
        withoutPoint: [{ pincode: '999003', ...place }],
      },
      'A',
    ),
  ).toEqual([
    'No pincode moves.',
    'A would answer for 1 pincode.',
    'The directory does not have the pincode 999990. It answers nothing until an import brings it.',
    '1 pincode in the districts that its circles reach has no point, so no circle covers it: 999003. Add it as a pincode.',
  ])
})

const LUCKNOW = { district: 'Lucknow', state: 'UTTAR_PRADESH' } as const

it('says what shoppers of the area will read, as the admin types it (#428)', () => {
  const promise = {
    rule: 'IN_DAYS',
    fewestDays: '2',
    mostDays: '4',
    cashOnDelivery: false,
  } as const
  expect(readsOf(promise, LUCKNOW)).toBe('Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.')
  expect(readsOf({ ...promise, mostDays: '2', cashOnDelivery: true }, LUCKNOW)).toBe(
    'Delivery to Lucknow, Uttar Pradesh in 2 days. Cash on Delivery is available.',
  )
  expect(readsOf({ ...promise, rule: 'NOT_DELIVERED' }, LUCKNOW)).toBe(
    'We do not deliver to Lucknow, Uttar Pradesh yet. Try another address.',
  )
  expect(readsOf({ ...promise, rule: 'NOT_DECIDED' }, undefined)).toBe(
    'We cannot say yet how long delivery to the district of their pincode takes.',
  )
})

it('says nothing while the days are not two numbers from 1 to 30, the fewest first', () => {
  const promise = {
    rule: 'IN_DAYS',
    fewestDays: '2',
    mostDays: '4',
    cashOnDelivery: false,
  } as const
  expect(readsOf({ ...promise, fewestDays: '' }, LUCKNOW)).toBeNull()
  expect(readsOf({ ...promise, mostDays: '31' }, LUCKNOW)).toBeNull()
  expect(readsOf({ ...promise, fewestDays: '5' }, LUCKNOW)).toBeNull()
  expect(readsOf({ ...promise, fewestDays: ' 1 ', mostDays: '30' }, LUCKNOW)).toBe(
    'Delivery to Lucknow, Uttar Pradesh in 1 to 30 days.',
  )
})

it('counts each part of what an area covers, for its tile', () => {
  const chosen = draft({
    states: ['GOA', 'KERALA'],
    districts: [{ state: 'LADAKH', name: 'Leh' }],
    pincodes: '999001, 999002\n999001 12',
    circles: [],
  })
  expect(partCountOf(chosen, 'states')).toBe('2 chosen')
  expect(partCountOf(chosen, 'districts')).toBe('1 chosen')
  // The same pincode twice, and a word that is no pincode, count once and not at all.
  expect(partCountOf(chosen, 'pincodes')).toBe('2 typed')
  expect(partCountOf(chosen, 'circles')).toBe('None')
  expect(partCountOf(draft({ circles: [{ point: '26.8, 80.9', km: '5' }] }), 'circles')).toBe(
    '1 circle',
  )
})

it('opens a part when the area already has something in it', () => {
  const empty = draft({ pincodes: '  ' })
  for (const part of ['states', 'districts', 'pincodes', 'circles'] as const)
    expect(hasPart(empty, part), part).toBe(false)
  expect(hasPart(draft({ states: ['GOA'] }), 'states')).toBe(true)
  expect(hasPart(draft({ districts: [{ state: 'GOA', name: 'North Goa' }] }), 'districts')).toBe(
    true,
  )
  expect(hasPart(draft({ pincodes: '999001' }), 'pincodes')).toBe(true)
  expect(hasPart(draft({ circles: [{ point: '', km: '' }] }), 'circles')).toBe(true)
})

it('finds the part of a field with a mistake, so that it opens first', () => {
  expect(partOfField('pincodes')).toBe('pincodes')
  expect(partOfField('circles.0.point')).toBe('circles')
  expect(partOfField('circles.2.km')).toBe('circles')
  expect(partOfField('name')).toBeNull()
  expect(partOfField('fewestDays')).toBeNull()
})
