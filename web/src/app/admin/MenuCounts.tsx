import { reviewsIfAny, summaryIfAny } from './counts'

/** The orders to pack, in a pill of the menu or on the phone's bag; nothing when there are none or nobody knows. */
export async function ToPack({ onTheBag = false }: { onTheBag?: boolean }) {
  const summary = await summaryIfAny()
  return <Pill count={summary?.toPack.orders ?? 0} words="to pack" onTheBag={onTheBag} />
}

/** The reviews to check (#161), in a pill of the menu. */
export async function ReviewsToCheck() {
  return <Pill count={(await reviewsIfAny()) ?? 0} words="to check" />
}

/** Teal with dark text, and nothing at 0. A screen reader hears "Orders, 3 to pack". */
export function Pill(props: { count: number; words: string; onTheBag?: boolean }) {
  const { count, words, onTheBag = false } = props
  if (count === 0) return null
  const number = count.toLocaleString('en-IN')
  return (
    <>
      <span
        aria-hidden
        className={`inline-flex h-5.5 min-w-5.5 items-center justify-center rounded-full bg-primary px-1.5 text-xs font-semibold text-foreground tabular-nums ${onTheBag ? 'absolute top-0 -right-1' : ''}`}
      >
        {number}
      </span>
      <span className="sr-only">{`, ${number} ${words}`}</span>
    </>
  )
}
