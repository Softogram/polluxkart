import { Badge } from '@/components/ui/Badge'
import type { components } from '@/lib/api/schema'
import { starsInWords } from '@/lib/review-words'
import { Stars } from './Stars'

type Item = components['schemas']['ReviewItem']

/**
 * One published review. Everything in it was typed by a shopper and is shown as letters: React makes no element
 * of a "<b>" in it. Its line breaks stay.
 *
 * @param day when it was published, in words of the server
 */
export function ReviewCard({ item, day }: { item: Item; day: string }) {
  const { rating, title, text, shownAs, version } = item
  return (
    <article className="space-y-2 border-t border-border pt-4">
      <Stars filled={rating}>{`${starsInWords(rating)} out of 5`}</Stars>
      <h3 className="font-semibold break-words">{title}</h3>
      <p className="break-words whitespace-pre-line">{text}</p>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted-foreground">
        <span className="break-words">{shownAs}</span>
        <Badge kind="secondary">Verified purchase</Badge>
        {version && <span className="break-words">Bought: {version}</span>}
        <span>{day}</span>
      </div>
    </article>
  )
}
