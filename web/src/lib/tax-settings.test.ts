import { expect, it } from 'vitest'
import { COMPLETE, CONTACT, EVERYTHING, NOTHING_YET } from '@/test/tax-settings'
import { missingIn, missingOnPages } from './tax-settings'

it.each([
  ['nothing', COMPLETE, null],
  ['the details', { ...NOTHING_YET, signature: COMPLETE.signature }, 'the details'],
  [
    'the signature',
    { ...COMPLETE, signature: NOTHING_YET.signature, complete: false },
    'the signature',
  ],
  ['both', NOTHING_YET, 'the details and the signature'],
])('says that an invoice still needs %s', (_, settings, words) => {
  expect(missingIn(settings)).toBe(words)
})

it.each([
  ['nothing', EVERYTHING, null],
  ['nothing, also without a signature', { ...EVERYTHING, signature: NOTHING_YET.signature }, null],
  ['the contact', COMPLETE, 'customer care and the grievance officer'],
  ['the details', { ...NOTHING_YET, contact: CONTACT }, 'the details'],
  ['both', NOTHING_YET, 'the details and customer care and the grievance officer'],
])('says that every page still needs %s', (_, settings, words) => {
  expect(missingOnPages(settings)).toBe(words)
})
