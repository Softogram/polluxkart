import { X } from 'lucide-react'
import type { Route } from 'next'
import Link from 'next/link'

export interface ChosenFilter {
  /** Such as "Samsung" or "Up to ₹20,000". */
  text: string
  /** The same page without this one. */
  without: Route
}

interface Props {
  filters: ChosenFilter[]
  isCentered?: boolean
}

/** What was chosen for a list. A press takes one away. */
export function ChosenFilters({ filters, isCentered = false }: Props) {
  return (
    <ul
      aria-label="Chosen filters"
      className={`flex flex-wrap gap-2 ${isCentered ? 'justify-center' : ''}`}
    >
      {filters.map(({ text, without }) => (
        <li key={without}>
          <Link
            href={without}
            replace
            scroll={false}
            prefetch={false}
            aria-label={`Take away ${text}`}
            className="inline-flex min-h-11 items-center gap-2 rounded-md border border-input px-3 py-2 text-sm break-words transition-colors hover:bg-accent hover:text-accent-foreground"
          >
            {text}
            <X aria-hidden className="size-4 shrink-0" />
          </Link>
        </li>
      ))}
    </ul>
  )
}
