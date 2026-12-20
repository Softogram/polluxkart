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
      {page > 1 && <PageLink address={addressOf(page - 1)}>Previous page</PageLink>}
      <p>
        Page {page} of {last}
      </p>
      {page < last && <PageLink address={addressOf(page + 1)}>Next page</PageLink>}
    </nav>
  )
}

/** As high as a thumb needs it. */
function PageLink({ address, children }: { address: Route; children: string }) {
  return (
    <span className="inline-flex min-h-11 items-center">
      <TextLink href={address}>{children}</TextLink>
    </span>
  )
}
