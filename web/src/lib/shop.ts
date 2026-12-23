// make shop writes this file from shop.json. Change the name and the address there.

/** What shoppers and admins know the shop by. */
export const SHOP_NAME = 'PolluxKart'

/** The name as the logo writes it: the second part, if there is one, has the second colour. */
export const SHOP_NAME_IN_COLOURS: readonly [string, string] = ['Pollux', 'Kart']

/** Where the real shop is. Every copy of it, such as staging, has another SITE_PUBLIC_URL. */
export const SHOP_ADDRESS = 'https://polluxkart.example'
