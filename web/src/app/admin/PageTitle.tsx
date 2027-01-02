import { ChevronRight } from 'lucide-react'
import type { Route } from 'next'
import type { ReactNode } from 'react'
import { TextLink } from '@/components/ui/TextLink'

interface Props {
  /** Where the page stands, from its area on, when it is a page inside an area, such as one order. */
  crumbs?: { href: Route; text: string }[]
  title: string
  /** Beside the title, such as the status of an order. */
  beside?: ReactNode
  /** One quiet line below it. */
  line?: ReactNode
  /** At the right of it on a laptop, and below it on a phone. */
  aside?: ReactNode
  /** At the left of the title and its line, such as the picture of a product. */
  picture?: ReactNode
}

/**
 * The top of an admin page in look B (#424): where you are, the title, and one quiet line. The crumbs end with the
 * page itself, which is no link.
 */
export function PageTitle({ crumbs, title, beside, line, aside, picture }: Props) {
  return (
    <div className="space-y-3">
      {crumbs && (
        <nav aria-label="Where you are">
          <ol className="flex flex-wrap items-center gap-x-2 text-sm">
            {crumbs.map(({ href, text }) => (
              <li key={href} className="flex items-center gap-2">
                <TextLink href={href} standsAlone>
                  {text}
                </TextLink>
                <ChevronRight aria-hidden className="size-3.5 text-muted-foreground" />
              </li>
            ))}
            <li aria-current="page" className="break-all">
              {title}
            </li>
          </ol>
        </nav>
      )}
      <div className="flex flex-col gap-3 lg:flex-row lg:items-end lg:justify-between lg:gap-6">
        <div className="flex min-w-0 items-center gap-5">
          {picture}
          <div className="min-w-0 space-y-1">
            <div className="flex flex-wrap items-center gap-3">
              <h1 className="font-heading text-2xl font-bold wrap-anywhere sm:text-3xl">{title}</h1>
              {beside}
            </div>
            {line && <p className="text-sm text-muted-foreground">{line}</p>}
          </div>
        </div>
        {aside}
      </div>
    </div>
  )
}
