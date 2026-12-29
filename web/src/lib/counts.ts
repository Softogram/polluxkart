/**
 * A number with its word, as India writes numbers: "1 product", "14 products", "1,20,000 products". The word for
 * many is the word for one with an "s", unless it is given.
 */
export const countOf = (number: number, one: string, many = `${one}s`): string =>
  `${number.toLocaleString('en-IN')} ${number === 1 ? one : many}`
