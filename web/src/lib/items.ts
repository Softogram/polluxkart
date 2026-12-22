/** "1 item" or "3 items". Apart from the cart's other words, because the count in the header of every page needs it. */
export const itemsIn = (units: number): string => (units === 1 ? '1 item' : `${units} items`)
