type InAddress = Record<string, string | string[] | undefined>

/**
 * The filters of a list, from the address of the page. The same filters in any order give the same
 * text, so that they share one kept answer and one address for search engines.
 *
 * Name every filter that the page knows, with the value that it has anyway, or '' for none:
 * filtersIn(await searchParams, { brand: '', sort: 'popular', page: '1' })
 */
export function filtersIn(address: InAddress, known: Record<string, string>): URLSearchParams {
  const filters = new URLSearchParams()
  for (const name of Object.keys(known).sort()) {
    const values = new Set([address[name] ?? []].flat())
    for (const value of [...values].sort()) {
      if (value !== '' && value !== known[name]) filters.append(name, value)
    }
  }
  return filters
}
