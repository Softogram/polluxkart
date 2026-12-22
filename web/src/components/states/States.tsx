import { SearchX, type LucideIcon } from 'lucide-react'
import type { Route } from 'next'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { buttonStyle } from '@/components/ui/Button'
import { ChosenFilters, type ChosenFilter } from './ChosenFilters'
import { Message } from './Message'

/*
 * What a list or a page shows when it has no content to show. They are four different things:
 * "nothing is here yet" and "your filters matched nothing" lead people to different places.
 * The fourth is in Failed.tsx: every page brings it along, and these three would make it larger.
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
  isPage?: boolean
  /** It takes the place of a form after sending, so the title takes the focus. */
  takesFocus?: boolean
  children: ReactNode
}

/** Nothing exists yet. */
export function Empty({ icon, title, next, isPage, takesFocus, children }: EmptyProps) {
  return (
    <Message icon={icon} title={title} isPage={isPage} takesFocus={takesFocus}>
      <p className="text-muted-foreground">{children}</p>
      <Link href={next.href} className={buttonStyle()}>
        {next.text}
      </Link>
    </Message>
  )
}

interface NoMatchesProps {
  filters: ChosenFilter[]
  /** The same page without the filters. It keeps the category. */
  withoutFilters: Route
}

/** Something exists, but the filters leave nothing of it. */
export function NoMatches({ filters, withoutFilters }: NoMatchesProps) {
  return (
    <Message icon={SearchX} title="Nothing matches your filters">
      <ChosenFilters filters={filters} isCentered />
      <Link href={withoutFilters} replace scroll={false} className={buttonStyle()}>
        Clear filters
      </Link>
    </Message>
  )
}
