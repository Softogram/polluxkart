import { Star } from 'lucide-react'

/**
 * Five stars, as many filled as given, and always the number in words beside them: never stars alone, which
 * not everybody can see or tell apart. The stars are only for the eye.
 */
export function Stars({ filled, children }: { filled: number; children: string }) {
  return (
    <span className="inline-flex flex-wrap items-center gap-2">
      <span aria-hidden className="inline-flex gap-0.5">
        {[1, 2, 3, 4, 5].map((star) =>
          star <= filled ? (
            <Star key={star} className="size-4 fill-warning text-warning" />
          ) : (
            <Star key={star} className="size-4 text-muted-foreground" />
          ),
        )}
      </span>
      <span>{children}</span>
    </span>
  )
}
