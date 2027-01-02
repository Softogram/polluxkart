import { describe, expect, it } from 'vitest'
import { EVERY, moreInWords, pageWith, reviewsOf, waitingInWords } from './words'

describe('the addresses of every review (#428)', () => {
  it('leads to the reviews of one product on the page of every review', () => {
    expect(reviewsOf('0190a1b2-0000-7000-8000-00000000a560')).toBe(
      '/admin/reviews/every?product=0190a1b2-0000-7000-8000-00000000a560',
    )
  })

  it('keeps one address for one list: sorted, without what is the default, and from its first page', () => {
    const filters = new URLSearchParams('status=PENDING&page=3')
    expect(pageWith(filters, 'sort', 'NEWEST')).toBe(`${EVERY}?sort=NEWEST&status=PENDING`)
    expect(pageWith(filters, 'sort', 'OLDEST')).toBe(`${EVERY}?status=PENDING`)
    expect(pageWith(filters, 'page', '4')).toBe(`${EVERY}?page=4&status=PENDING`)
    expect(pageWith(filters, 'status')).toBe(EVERY)
  })
})

describe('the queue in words', () => {
  it('says how many wait, and which stands first', () => {
    expect(waitingInWords(1)).toBe('One waits to be checked.')
    expect(waitingInWords(4)).toBe(
      '4 wait to be checked. The one that waited longest stands first.',
    )
    expect(waitingInWords(1500)).toBe(
      '1,500 wait to be checked. The one that waited longest stands first.',
    )
  })

  it('counts the others that wait', () => {
    expect(moreInWords(1)).toBe('1 more waits')
    expect(moreInWords(3)).toBe('3 more wait')
    expect(moreInWords(12000)).toBe('12,000 more wait')
  })
})
