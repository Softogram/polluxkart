import { ChevronRight, type LucideIcon } from 'lucide-react'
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

/*
 * The parts of the settings pages in look B, the rule in words, then questions (#428): the rule now, the
 * questions, what shoppers read, and a column at the right.
 */

/** One question of a form, in a box of its own, with its number in a circle before it. */
export function Question({
  number,
  title,
  line,
  id,
  children,
}: {
  number: number
  /** The question, such as "What does delivery cost?", which is also the name of the box. */
  title: string
  /** One sentence under it, such as how to answer. */
  line?: ReactNode
  /** The id of the heading, for a group of choices that the question names. */
  id?: string
  children: ReactNode
}) {
  return (
    <section
      aria-label={title}
      className="min-w-0 space-y-4 rounded-xl border border-border bg-card p-5"
    >
      <div className="flex items-start gap-3">
        <span
          aria-hidden
          className="inline-flex size-7 shrink-0 items-center justify-center rounded-full bg-secondary text-sm font-semibold text-secondary-foreground"
        >
          {number}
        </span>
        <div className="min-w-0 space-y-1">
          <h2 id={id} className="font-heading text-lg font-semibold">
            {title}
          </h2>
          {line && <p className="text-sm">{line}</p>}
        </div>
      </div>
      {children}
    </section>
  )
}

export interface Tile {
  /** Such as "Below ₹499". */
  label: string
  /** Such as "₹49", large. */
  value: string
  icon: LucideIcon
}

const TILE_COLUMNS = { 1: '', 2: 'lg:grid-cols-2', 3: 'lg:grid-cols-3' }

/**
 * The rule as it holds now, in one sentence on sage at the top of the page, with its numbers in tiles below it: in
 * one row on a laptop, one under the other on a phone.
 */
export function RuleNow({ words, tiles }: { words: string; tiles: readonly Tile[] }) {
  return (
    <section
      aria-label="The rule now"
      className="space-y-5 rounded-xl bg-secondary p-6 text-secondary-foreground"
    >
      <div className="space-y-2">
        <h2 className="font-body text-sm font-semibold">The rule now</h2>
        <p className="max-w-3xl font-heading text-xl font-medium">{words}</p>
      </div>
      <ul
        className={`grid gap-3 ${TILE_COLUMNS[Math.min(tiles.length, 3) as keyof typeof TILE_COLUMNS]}`}
      >
        {tiles.map(({ label, value, icon: Icon }) => (
          <li
            key={label}
            className="flex items-center gap-4 rounded-lg bg-background p-4 text-foreground"
          >
            <span className="inline-flex shrink-0 rounded-full bg-secondary p-3 text-secondary-foreground">
              <Icon aria-hidden className="size-5" />
            </span>
            <p className="min-w-0">
              <span className="block text-sm">{label}</span>
              <span className="block font-heading text-xl font-bold">{value}</span>
            </p>
          </li>
        ))}
      </ul>
    </section>
  )
}

/** What shoppers read, or another picture of the result, on sage at the right of the questions. */
export function Reads({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section
      aria-label={title}
      className="min-w-0 space-y-4 rounded-xl bg-secondary p-5 text-sm text-secondary-foreground"
    >
      <h2 className="font-heading text-base font-semibold">{title}</h2>
      {children}
    </section>
  )
}

/** One thing that shoppers read, on white inside `Reads`, so that a quiet grey line in it stays readable. */
export function Slip({ children }: { children: ReactNode }) {
  return (
    <div className="min-w-0 space-y-2 rounded-lg bg-background p-4 break-words text-foreground">
      {children}
    </div>
  )
}

/**
 * The box that decides, set off by a line of `primary-dark` all round, such as "What changes" with its "Save", or
 * the open part of the tax settings.
 */
export function Deciding({
  title,
  label,
  children,
}: {
  title?: string
  /** The name of a box whose heading is inside its children. */
  label?: string
  children: ReactNode
}) {
  return (
    <section
      aria-label={title ?? label}
      className="min-w-0 space-y-4 rounded-xl border-2 border-primary-dark bg-card p-5"
    >
      {title && <h2 className="font-heading text-lg font-semibold">{title}</h2>}
      {children}
    </section>
  )
}

/** The look of a choice tile, chosen or not. */
const TILE_LOOKS = {
  chosen: 'border-primary-dark bg-secondary text-secondary-foreground',
  other: 'border-border bg-card text-card-foreground',
}

/**
 * One of a few answers to a question, as a tile with a name and a line, such as "A share of the goods" of a coupon.
 * It is a radio button inside its label, so a press anywhere on the tile chooses it, and the keys move between tiles.
 */
export function ChoiceTile({
  name,
  value,
  checked,
  onChange,
  title,
  line,
}: {
  name: string
  value: string
  checked: boolean
  onChange: () => void
  title: string
  line?: string
}) {
  return (
    <label
      className={`flex min-h-11 cursor-pointer items-start gap-3 rounded-lg border-2 p-4 text-sm ${TILE_LOOKS[checked ? 'chosen' : 'other']}`}
    >
      <input
        type="radio"
        name={name}
        value={value}
        checked={checked}
        onChange={onChange}
        className="mt-0.5 size-4 shrink-0 accent-primary"
      />
      <span className="min-w-0 space-y-1 break-words">
        <span className="block font-semibold">{title}</span>
        {line && <span className="block">{line}</span>}
      </span>
    </label>
  )
}

const SIDES = {
  /** 320 pixels, such as what shoppers read. */
  narrow: 'space-y-5 lg:w-80 lg:shrink-0',
  /** 360 pixels, such as "Try it" of a courier. */
  wide: 'space-y-5 lg:w-90 lg:shrink-0',
}

/**
 * The questions at the left and a column at the right on a laptop, 24 pixels apart; one column on a phone, the right
 * one below. The right one does not stick, so that it never covers what it explains.
 */
export function Columns({
  side,
  width = 'narrow',
  children,
}: {
  /** Null keeps the column empty, so that the questions are as wide as on the pages that have one. */
  side: ReactNode
  width?: keyof typeof SIDES
  children: ReactNode
}) {
  return (
    <div className="flex flex-col gap-6 lg:flex-row lg:items-start">
      <div className="min-w-0 flex-1 space-y-5">{children}</div>
      <div className={SIDES[width]}>{side}</div>
    </div>
  )
}

/**
 * A way to another page, as a tile with its sign and an arrow, such as "Orders of this account" (look B of #428). The
 * whole tile is the link, and it turns lime under the mouse, as outline buttons do.
 */
export function Way({
  href,
  icon: Icon,
  children,
}: {
  href: Route
  icon: LucideIcon
  children: string
}) {
  return (
    <Link
      href={href}
      className="flex min-h-11 items-center gap-3 rounded-lg border border-border bg-card px-4 py-3 text-sm font-medium text-card-foreground hover:bg-accent hover:text-accent-foreground"
    >
      <Icon aria-hidden className="size-5 shrink-0" />
      <span className="min-w-0 flex-1">{children}</span>
      <ChevronRight aria-hidden className="size-5 shrink-0" />
    </Link>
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
