import { expect, it } from 'vitest'
import { fileDayInIndia, readableDate, readableDay, readableMoment, readableTime } from './dates'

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

// W3 of docs/design/test/issue-151-returns.md
it('writes a day as the API names it, the same day wherever the server is', () => {
  expect(readableDate('2027-01-09')).toBe('9 January 2027')
  expect(readableDate('2026-12-31')).toBe('31 December 2026')
  expect(readableDate('2028-02-29')).toBe('29 February 2028')
})

it('writes the time of day in India, beside the day that it belongs to', () => {
  // 20:35 in London is 2:05 the next morning in India.
  expect(readableTime('2026-12-19T20:35:00Z')).toBe('2:05 am')
  expect(readableTime('2026-12-21T09:35:00Z')).toBe('3:05 pm')
  expect(readableTime('2026-12-21T06:30:00Z')).toBe('12:00 pm')
})
