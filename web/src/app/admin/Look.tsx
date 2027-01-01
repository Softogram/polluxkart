import type { Route } from 'next'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { buttonStyle } from '@/components/ui/Button'
import type { components } from '@/lib/api/schema'

/*
 * The parts that the pages of products, categories, brands and stock share in look B, step by step (#426): boxes,
 * pictures beside a name, tabs and tables.
 */

/** A part of a page: `rounded-xl border bg-card p-5`, with 24 pixels between two of them. */
export function Box({
  title,
  aside,
  label,
  children,
}: {
  title?: string
  /** At the right of the title, such as "Change". */
  aside?: ReactNode
  /** The name of a box without a title, for a screen reader. */
  label?: string
  children: ReactNode
}) {
  return (
    <section
      aria-label={title ?? label}
      className="min-w-0 space-y-4 rounded-xl border border-border bg-card p-5"
    >
      {title && (
        <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
          <h2 className="font-heading text-lg font-semibold">{title}</h2>
          {aside}
        </div>
      )}
      {children}
    </section>
  )
}

/** The main button of a page, at the right of its title on a laptop, and as wide as the screen below it on a phone. */
export function MainLink({ href, children }: { href: Route; children: ReactNode }) {
  return (
    <Link href={href} className={buttonStyle({ size: 'phoneWide' })}>
      {children}
    </Link>
  )
}

const THUMBS = {
  /** In a row of a table. */
  row: { sizes: '44px', box: 'size-11' },
  /** On a card of a phone. */
  card: { sizes: '56px', box: 'size-14' },
  /** Beside the title of a page. */
  page: { sizes: '96px', box: 'size-24' },
}

type Thumbnail = components['schemas']['ProductAdminThumbnail']

/** The first picture, or an empty square of its size. The name beside it says what it is. */
export function Thumb({
  picture,
  size,
}: {
  picture: Thumbnail | null | undefined
  size: keyof typeof THUMBS
}) {
  const { sizes, box } = THUMBS[size]
  return picture ? (
    <ProductPicture
      files={picture.files}
      alt=""
      sizes={sizes}
      className={`${box} shrink-0 rounded-md border border-border`}
    />
  ) : (
    <div className={`${box} shrink-0 rounded-md border border-border bg-muted`} />
  )
}

/** Tabs that are links to lists, with a line under the one shown. */
export function Tabs({
  label,
  tabs,
}: {
  label: string
  tabs: { text: string; href: Route; isShown: boolean }[]
}) {
  return (
    <nav
      aria-label={label}
      className="-mx-4 overflow-x-auto border-b border-border px-4 sm:mx-0 sm:px-0"
    >
      <ul className="-mb-px flex gap-1 whitespace-nowrap">
        {tabs.map(({ text, href, isShown }) => (
          <li key={href}>
            <Link
              href={href}
              aria-current={isShown ? 'page' : undefined}
              className={`inline-flex min-h-11 min-w-11 items-center justify-center border-b-2 px-3 text-sm text-foreground ${isShown ? 'border-primary-dark font-semibold' : 'border-transparent font-medium hover:border-border'}`}
            >
              {text}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  )
}

/** The head of a column of a table, on `bg-muted`, at the right for numbers. */
export const TH = 'border-b border-border bg-muted px-3 py-2 text-left font-semibold'
export const TH_NUMBER = 'border-b border-border bg-muted px-3 py-2 text-right font-semibold'
/** A cell. */
export const TD = 'border-b border-border px-3 py-3 align-middle'
export const TD_NUMBER =
  'border-b border-border px-3 py-3 text-right align-middle whitespace-nowrap tabular-nums'
/** A table that stands on a laptop only; the page gives a phone cards instead. */
export const TABLE =
  'hidden w-full border-separate border-spacing-0 overflow-hidden rounded-xl border border-border bg-card text-sm lg:table'
/** The cards of a phone, one list in one box. */
export const CARDS =
  'divide-y divide-border overflow-hidden rounded-xl border border-border bg-card lg:hidden'
