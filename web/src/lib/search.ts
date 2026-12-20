/** As much as the API reads. */
export const LONGEST_SEARCH = 100

/** What the address of /search looks for. Anybody can write an address, so it can hold anything. */
export function searchedText(typed: string | null | undefined): string {
  // The end may fall into the middle of an emoji, and half of one cannot stand in an address.
  return (typed ?? '').trim().slice(0, LONGEST_SEARCH).toWellFormed()
}
