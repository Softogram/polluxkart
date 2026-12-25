'use client'

import { LoaderCircle } from 'lucide-react'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { explain } from '@/lib/api/explain'
import { save } from '@/lib/download'
import { creditNoteOfOrder, fileNameOf, invoiceOfOrder, paperForAdmin } from '@/lib/invoices'

interface OfOrder {
  /** The shopper's own order that it belongs to. Without it, an admin asks, by the number of the paper. */
  order?: string
}

/** Downloads the PDF of a GST invoice (#156). Its number is such as PK/26-27/000123. */
export const DownloadInvoice = ({ invoice, order }: OfOrder & { invoice: string }) => (
  <Download paper="invoice" number={invoice} order={order} />
)

/** Downloads the PDF of the credit note that took an invoice back (#388). Its number is such as CN/26-27/000012. */
export const DownloadCreditNote = ({ creditNote, order }: OfOrder & { creditNote: string }) => (
  <Download paper="credit note" number={creditNote} order={order} />
)

const OF_ORDER = { invoice: invoiceOfOrder, 'credit note': creditNoteOfOrder }

/**
 * It is a button and not a link, because a link would show the shopper a page of code when the file cannot be fetched,
 * and this says it in words.
 */
function Download({
  paper,
  number,
  order,
}: OfOrder & { paper: keyof typeof OF_ORDER; number: string }) {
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
      save(
        await (order ? OF_ORDER[paper](order) : paperForAdmin(number)),
        fileNameOf(paper, number),
      )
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
        aria-label={`Download ${paper} ${number}`}
        aria-disabled={isBusy || !canPress || undefined}
        aria-busy={isBusy || undefined}
        onClick={() => void download()}
      >
        {isBusy && <LoaderCircle aria-hidden className="animate-spin" />}
        {`Download ${paper}`}
      </Button>
      <p role="status" className="text-sm">
        {done && `The ${paper} is downloading.`}
      </p>
    </div>
  )
}

const nothingToWatch = () => () => {}
