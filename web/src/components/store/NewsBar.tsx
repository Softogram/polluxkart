import { Megaphone } from 'lucide-react'
import { PAGE_WIDTH } from '@/components/ui/page-width'

/**
 * The thin bar with news above the header, as the owner picked it (#407): one sentence that an admin wrote, as plain
 * text. It stands in every page, so it holds only a few elements, and it scrolls away with the page. The drawing
 * stands in the text, so that it stays beside the first word when the sentence goes on in a second line.
 */
export function NewsBar({ sentence }: { sentence: string }) {
  return (
    <section
      aria-label="News"
      className="flex min-h-11 items-center bg-foreground text-sm font-medium text-background"
    >
      <p className={`${PAGE_WIDTH} min-w-0 py-2 text-center text-balance break-words`}>
        <Megaphone aria-hidden className="mr-2 inline size-4 align-text-bottom" />
        {sentence}
      </p>
    </section>
  )
}
