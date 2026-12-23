'use client'

import { LoaderCircle } from 'lucide-react'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { TextLink } from '@/components/ui/TextLink'
import { explain } from '@/lib/api/explain'
import { buyAgain, noteOf, summaryOf, type BoughtAgain } from '@/lib/buy-again'

type News = { kind: 'bought'; bought: BoughtAgain } | { kind: 'failed'; text: string }

/**
 * "Buy again" (#356): puts the lines of this order that are still on sale into the shopper's cart, and stays on the
 * page. What happened stands below the button, also for a screen reader, with every line that could not go in. The
 * server decides what goes in; this only tells what it said.
 */
export function BuyAgain({ number }: { number: string }) {
  const [news, setNews] = useState<News | null>(null)
  const [isBusy, setBusy] = useState(false)
  // A second press while the first is worked on does nothing, also before the page shows that it is busy.
  const busy = useRef(false)
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )

  async function press() {
    if (busy.current || !canPress) return
    busy.current = true
    setBusy(true)
    setNews(null)
    try {
      setNews({ kind: 'bought', bought: await buyAgain(number) })
    } catch (error) {
      setNews({ kind: 'failed', text: explain(error) })
    } finally {
      busy.current = false
      setBusy(false)
    }
  }

  const notes =
    news?.kind === 'bought'
      ? news.bought.lines.map(noteOf).filter((note): note is string => note !== null)
      : []

  return (
    <div className="space-y-2">
      {/* Not disabled while busy, which would take the focus away from the button. */}
      <Button
        kind="outline"
        aria-disabled={isBusy || !canPress || undefined}
        aria-busy={isBusy || undefined}
        onClick={() => void press()}
      >
        {isBusy && <LoaderCircle aria-hidden className="animate-spin" />}
        Buy again
      </Button>
      <div role="status" className="space-y-2 text-sm">
        {news?.kind === 'failed' && <p className="text-destructive">{news.text}</p>}
        {news?.kind === 'bought' && (
          <>
            <p className="font-medium">{summaryOf(news.bought)}</p>
            {notes.length > 0 && (
              <ul className="list-disc space-y-1 pl-5">
                {notes.map((note) => (
                  <li key={note}>{note}</li>
                ))}
              </ul>
            )}
            {news.bought.inCart > 0 && (
              <TextLink href="/cart" prefetch={false} standsAlone>
                Go to your cart
              </TextLink>
            )}
          </>
        )}
      </div>
      <p className="hidden text-sm text-muted-foreground noscript:block">
        Buying again needs JavaScript.
      </p>
    </div>
  )
}

const nothingToWatch = () => () => {}
