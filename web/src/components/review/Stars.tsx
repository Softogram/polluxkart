import { Star } from 'lucide-react'
import { filledBy, ratingInShort, ratingInWords, type Rating } from '@/lib/review-words'

/**
 * Five stars, as many filled as given, and always the number in words beside them: never stars alone, which
 * not everybody can see or tell apart. The stars are only for the eye.
 */
export function Stars({ filled, children }: { filled: number; children: string }) {
  return (
    <span className="inline-flex flex-wrap items-center gap-2">
      <FiveStars filled={filled} className="gap-0.5" size="size-4" />
      <span>{children}</span>
    </span>
  )
}

/**
 * The stars on the card of a product (#396): one short line, "4.3 (12)", that fits the narrow card of a phone. A screen
 * reader says the whole sentence. Only for a product with a published review; any other card has no such line.
 */
export function CardStars({ rating }: { rating: Rating }) {
  return (
    <p className="flex flex-wrap items-center gap-x-1 text-xs text-muted-foreground">
      <FiveStars filled={filledBy(rating.averageTenths)} size="size-3" />
      <span aria-hidden>{ratingInShort(rating)}</span>
      <span className="sr-only">{ratingInWords(rating)}</span>
    </p>
  )
}

interface FiveStarsProps {
  filled: number
  size: 'size-3' | 'size-4'
  className?: string
}

function FiveStars({ filled, size, className = '' }: FiveStarsProps) {
  return (
    <span aria-hidden className={`inline-flex ${className}`}>
      {[1, 2, 3, 4, 5].map((star) => (
        <Star
          key={star}
          className={`${size} ${star <= filled ? 'fill-warning text-warning' : 'text-muted-foreground'}`}
        />
      ))}
    </span>
  )
}
