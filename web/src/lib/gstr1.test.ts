import { expect, it } from 'vitest'
import { fileNameOfGstr1, periodsUntil, type Period } from './gstr1'

const texts = (periods: Period[]) => periods.map(({ text }) => text)
const running = (periods: Period[]) =>
  periods.filter(({ isRunning }) => isRunning).map(({ text }) => text)

// W1 of docs/design/test/issue-158-gstr1-export.md
it('lists every month and quarter of this financial year and of the one before, the newest first', () => {
  const { months, quarters } = periodsUntil('2026-12-28')

  expect(texts(months)).toEqual([
    'December 2026',
    'November 2026',
    'October 2026',
    'September 2026',
    'August 2026',
    'July 2026',
    'June 2026',
    'May 2026',
    'April 2026',
    'March 2026',
    'February 2026',
    'January 2026',
    'December 2025',
    'November 2025',
    'October 2025',
    'September 2025',
    'August 2025',
    'July 2025',
    'June 2025',
    'May 2025',
    'April 2025',
  ])
  expect(texts(quarters)).toEqual([
    'October to December 2026',
    'July to September 2026',
    'April to June 2026',
    'January to March 2026',
    'October to December 2025',
    'July to September 2025',
    'April to June 2025',
  ])
  expect(months[0]).toEqual({
    month: '2026-12',
    span: 'MONTH',
    text: 'December 2026',
    isRunning: true,
  })
  expect(quarters[3]).toEqual({
    month: '2026-01',
    span: 'QUARTER',
    text: 'January to March 2026',
    isRunning: false,
  })
})

// W2
it.each([
  // The last day of a financial year, and the first one of the next.
  ['2027-03-31', 'March 2027', 'January to March 2027', 'April 2025', 24],
  ['2027-04-01', 'April 2027', 'April to June 2027', 'April 2026', 13],
  // The first and the last day of a month and of a year.
  ['2027-01-01', 'January 2027', 'January to March 2027', 'April 2025', 22],
  ['2026-12-31', 'December 2026', 'October to December 2026', 'April 2025', 21],
])('on %s, only %s and %s are not over yet', (today, month, quarter, oldest, howMany) => {
  const { months, quarters } = periodsUntil(today)

  expect(running(months)).toEqual([month])
  expect(running(quarters)).toEqual([quarter])
  expect(months.at(-1)!.text).toBe(oldest)
  expect(months).toHaveLength(howMany)
})

// W3: the same names as in the header of the API's answer.
it.each([
  ['2026-12', 'MONTH', 'gstr-1-2026-12.zip'],
  ['2026-10', 'QUARTER', 'gstr-1-2026-10-to-2026-12.zip'],
  ['2026-11', 'QUARTER', 'gstr-1-2026-10-to-2026-12.zip'],
  ['2027-03', 'QUARTER', 'gstr-1-2027-01-to-2027-03.zip'],
] as const)('names the file of %s, %s', (month, span, name) => {
  expect(fileNameOfGstr1({ month, span })).toBe(name)
})
