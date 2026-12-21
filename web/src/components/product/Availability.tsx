/**
 * Whether the chosen version can be bought now, in words. Never a number: "only 2 left" would have to be true at
 * the moment somebody reads it, and the law calls a false one a dark pattern. Never "In stock" when nobody could
 * say. A screen reader says it again when somebody chooses another version.
 */
export function Availability({ inStock }: { inStock: boolean | undefined }) {
  if (inStock === undefined) {
    return (
      <p role="status" className="text-sm text-muted-foreground">
        We could not check the stock just now. Open the page again in a moment to see it.
      </p>
    )
  }
  // The colour is a dot beside the word, because white on this green is hard to read, and not everyone can tell
  // the colours apart.
  return inStock ? (
    <p
      role="status"
      className="flex items-center gap-2 font-medium text-foreground before:size-2.5 before:shrink-0 before:rounded-full before:bg-success"
    >
      In stock
    </p>
  ) : (
    <p
      role="status"
      className="flex items-center gap-2 font-medium text-destructive before:size-2.5 before:shrink-0 before:rounded-full before:bg-destructive"
    >
      Out of stock
    </p>
  )
}
