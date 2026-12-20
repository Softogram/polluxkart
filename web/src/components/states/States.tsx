import { CircleAlert, SearchX, type LucideIcon } from 'lucide-react'
import type { Route } from 'next'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { buttonStyle } from '@/components/ui/Button'
import { RetryButton } from './RetryButton'

/*
 * What a list or a page shows when it has no content to show. They are four different things:
 * "nothing is here yet" and "your filters matched nothing" lead people to different places.
 */

/** Content is on its way. Fill it with boxes as large as the content, so that nothing jumps. */
export function Loading({ what, children }: { what: string; children: ReactNode }) {
  return (
    <div role="status" aria-busy="true">
      <span className="sr-only">{what}</span>
      {children}
    </div>
  )
}

/** A grey box in the place of something that is loading. */
export function Skeleton({ size }: { size: string }) {
  return <div className={`animate-pulse rounded-md bg-primary/10 ${size}`} />
}

interface EmptyProps {
  icon: LucideIcon
  /** Says exactly what is empty: "No delivered orders", and not "No orders", under that tab. */
  title: string
  next: { href: Route; text: string }
  children: ReactNode
}

/** Nothing exists yet. */
export function Empty({ icon, title, next, children }: EmptyProps) {
  return (
    <Message icon={icon} title={title}>
      <p className="text-muted-foreground">{children}</p>
      <Link href={next.href} className={buttonStyle()}>
        {next.text}
      </Link>
    </Message>
  )
}

interface NoMatchesProps {
  filters: string[]
  /** The same page without the filters. It keeps the category. */
  withoutFilters: Route
}

/** Something exists, but the filters leave nothing of it. */
export function NoMatches({ filters, withoutFilters }: NoMatchesProps) {
  return (
    <Message icon={SearchX} title="Nothing matches your filters">
      <ul className="flex flex-wrap justify-center gap-2 text-sm">
        {filters.map((filter) => (
          <li key={filter} className="rounded-md border px-2.5 py-0.5">
            {filter}
          </li>
        ))}
      </ul>
      <Link href={withoutFilters} className={buttonStyle()}>
        Clear filters
      </Link>
    </Message>
  )
}

interface FailedProps {
  /** The request id. Support finds the log lines with it. */
  reference: string | null
  /** Without it, the server builds the page again. */
  onRetry?: () => unknown
  /** The sentence that says what happened. */
  children: ReactNode
}

/** Something went wrong. Never show made-up content instead. */
export function Failed({ reference, onRetry, children }: FailedProps) {
  return (
    <div role="alert">
      <Message icon={CircleAlert} title="That did not work">
        <p className="text-muted-foreground">{children}</p>
        <RetryButton onRetry={onRetry} />
        {reference && (
          <p className="text-xs text-muted-foreground">
            Reference: <span className="font-mono break-all select-all">{reference}</span>
          </p>
        )}
      </Message>
    </div>
  )
}

function Message(props: { icon: LucideIcon; title: string; children: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-4 px-4 py-16 text-center">
      <div className="flex size-20 items-center justify-center rounded-full bg-muted">
        <props.icon aria-hidden className="size-10 text-muted-foreground" />
      </div>
      <h2 className="text-2xl font-bold">{props.title}</h2>
      {props.children}
    </div>
  )
}
