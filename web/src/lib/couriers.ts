import type { components } from './api/schema'

/*
 * What the admin pages of couriers say about one (#148, #428). Only the API makes the tracking links; this only puts
 * a courier into words.
 */

export type Courier = components['schemas']['CourierAdminView']

/** Such as "track.example.com", the site of the courier's tracking page, or null without a page that reads. */
export function siteOf(trackingPage: string | null | undefined): string | null {
  if (!trackingPage) return null
  try {
    return new URL(trackingPage.replace('{number}', '1')).hostname
  } catch {
    return null
  }
}

/** What a shopper gets for a parcel of the courier, in the column "What shoppers get". */
export const whatShoppersGet = ({ trackingPage }: Pick<Courier, 'trackingPage'>): string =>
  trackingPage ? 'A link to follow the parcel' : 'The name and the number, no link'

/** The word for whether the courier is given new parcels, and the badge that it stands on. */
export const STANDING = {
  OFFERED: { text: 'Offered', badge: 'success' },
  HIDDEN: { text: 'Hidden', badge: 'outline' },
} as const
