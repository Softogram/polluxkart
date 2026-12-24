import { expect, it } from 'vitest'
import { COMPLETE, NOTHING_YET } from '@/test/tax-settings'
import { missingIn } from './tax-settings'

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
