import { describe, expect, it } from 'vitest'
import { siteOf, STANDING, whatShoppersGet } from './couriers'

describe('a courier in words (#428)', () => {
  it('names the site of its tracking page', () => {
    expect(siteOf('https://track.example.com/awb?number={number}')).toBe('track.example.com')
    expect(siteOf('https://courier.example/t/{number}')).toBe('courier.example')
  })

  it('names no site without a page, or for a page that does not read as an address', () => {
    expect(siteOf(null)).toBeNull()
    expect(siteOf(undefined)).toBeNull()
    expect(siteOf('')).toBeNull()
    expect(siteOf('not an address {number}')).toBeNull()
  })

  it('says what shoppers get for a parcel', () => {
    expect(whatShoppersGet({ trackingPage: 'https://courier.example/t/{number}' })).toBe(
      'A link to follow the parcel',
    )
    expect(whatShoppersGet({ trackingPage: null })).toBe('The name and the number, no link')
  })

  it('has a word for each standing, never only a colour', () => {
    expect(STANDING.OFFERED).toEqual({ text: 'Offered', badge: 'success' })
    expect(STANDING.HIDDEN).toEqual({ text: 'Hidden', badge: 'outline' })
  })
})
