import { expect, it } from 'vitest'
import { fileDayInIndia, readableDay, readableMoment } from './dates'

it('writes a moment as people in India read it, on a server that is elsewhere', () => {
  // Already the next day in India.
  expect(readableMoment('2026-12-19T20:35:00Z')).toBe('20 December 2026 at 2:05 am')
})

it('writes the day in India, also when it is already the next one there', () => {
  expect(readableDay('2026-12-19T20:35:00Z')).toBe('20 December 2026')
  expect(readableDay('2026-12-19T18:29:59Z')).toBe('19 December 2026')
})

it('names a file by the day in India, in an order that sorts as days do', () => {
  expect(fileDayInIndia('2026-12-22T18:30:00Z')).toBe('2026-12-23')
  expect(fileDayInIndia('2026-12-22T18:29:59Z')).toBe('2026-12-22')
  expect(fileDayInIndia('2027-01-04T00:00:00Z')).toBe('2027-01-04')
})
