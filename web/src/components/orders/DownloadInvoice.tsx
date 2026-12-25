'use client'

import { LoaderCircle } from 'lucide-react'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { explain } from '@/lib/api/explain'
import { save } from '@/lib/download'
import { fileNameOf, invoiceForAdmin, invoiceOfOrder } from '@/lib/invoices'

interface Props {
  /** The number of the invoice, such as PK/26-27/000123. */
  invoice: string
  /** The shopper's own order that it belongs to. Without it, an admin asks, by the number of the invoice. */
  order?: string
}

/**
 * Downloads the PDF of a GST invoice (#156). It is a button and not a link, because a link would show the shopper a
 * page of code when the file cannot be fetched, and this says it in words.
 */
export function DownloadInvoice({ invoice, order }: Props) {
  const [isBusy, setBusy] = useState(false)
  const [mistake, setMistake] = useState('')
  const [done, setDone] = useState(false)
  // A second press while the first is worked on does nothing, also before the page shows that it is busy.
  const busy = useRef(false)
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )

  async function download() {
    if (busy.current || !canPress) return
    busy.current = true
    setBusy(true)
    setMistake('')
    setDone(false)
    try {
      save(await (order ? invoiceOfOrder(order) : invoiceForAdmin(invoice)), fileNameOf(invoice))
      setDone(true)
    } catch (error) {
      setMistake(explain(error))
    } finally {
      busy.current = false
      setBusy(false)
    }
  }

  return (
    <div className="space-y-2">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      {/* Not disabled while busy, which would take the focus away from the button. */}
      <Button
        kind="outline"
        aria-label={`Download invoice ${invoice}`}
        aria-disabled={isBusy || !canPress || undefined}
        aria-busy={isBusy || undefined}
        onClick={() => void download()}
      >
        {isBusy && <LoaderCircle aria-hidden className="animate-spin" />}
        Download invoice
      </Button>
      <p role="status" className="text-sm">
        {done && 'The invoice is downloading.'}
      </p>
    </div>
  )
}

const nothingToWatch = () => () => {}
