import { describe, expect, it } from 'vitest'
import { aboutField, asTree, bpsOf, percentOf, type Category, type SpecField } from './category'

describe('a GST rate', () => {
  it.each([
    ['18', 1800],
    ['0', 0],
    ['0.25', 25],
    // 1.1 * 100 is 110.00000000000001 for a computer.
    ['1.1', 110],
    [' ', null],
  ])('%s percent is stored as %s', (percent, bps) => {
    expect(bpsOf(percent)).toBe(bps)
    expect(percentOf(bps)).toBe(percent.trim())
  })
})

it('puts each category below the one that it stands in, and keeps the order', () => {
  const category = (id: string, parent: string | null): Category => ({
    id,
    version: 0,
    parent,
    slug: id,
    name: id,
    hsnCode: null,
    gstRateBps: null,
  })

  const tree = asTree([category('cables', 'b'), category('a', null), category('b', null)])

  expect(tree.map(({ top, inside }) => [top.id, inside.map(({ id }) => id)])).toEqual([
    ['a', []],
    ['b', ['cables']],
  ])
})

it.each([
  ['CHOICE', null, ['Black', 'Blue'], 'Black, Blue'],
  ['NUMBER', 'GB', [], 'A number in GB'],
  ['NUMBER', null, [], 'A number'],
  ['YES_NO', null, [], 'Yes or no'],
] as const)('says what a specification is (%s)', (kind, unit, choices, text) => {
  const field: SpecField = {
    id: '1',
    version: 0,
    key: 'a',
    label: 'A',
    group: 'B',
    kind,
    unit,
    choices: [...choices],
    filterable: false,
    comparable: false,
    variant: false,
  }

  expect(aboutField(field)).toBe(text)
})
