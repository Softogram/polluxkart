import { expect, it, vi } from 'vitest'
import { COUNTRIES, countryName } from './country'

vi.mock('server-only', () => ({}))

it('knows every country once, with a name, and India first', () => {
  expect(COUNTRIES).toHaveLength(249)
  expect(new Set(COUNTRIES.map(({ code }) => code)).size).toBe(249)
  expect(COUNTRIES.filter(({ code, name }) => name === code)).toEqual([])
  expect(COUNTRIES.slice(0, 3).map(({ name }) => name)).toEqual([
    'India',
    'Afghanistan',
    'Åland Islands',
  ])
  expect(countryName('CN')).toBe('China')
})
