import type { Route } from 'next'
import { TextLink } from './TextLink'

interface Props {
  /** Counted from 1. */
  page: number
  last: number
  addressOf: (page: number) => Route
}

/** Leads through a long list. Nothing when there is one page only. */
export function Pages({ page, last, addressOf }: Props) {
  if (last <= 1) return null
  return (
    <nav aria-label="Pages" className="flex flex-wrap items-center gap-x-6 text-sm">
      {page > 1 && (
        <TextLink href={addressOf(page - 1)} standsAlone>
          Previous page
        </TextLink>
      )}
      <p>
        Page {page} of {last}
      </p>
      {page < last && (
        <TextLink href={addressOf(page + 1)} standsAlone>
          Next page
        </TextLink>
      )}
    </nav>
  )
}
