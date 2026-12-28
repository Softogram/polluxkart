'use client'

import { DownloadButton } from '@/components/ui/DownloadButton'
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

const Download = ({
  paper,
  number,
  order,
}: OfOrder & { paper: keyof typeof OF_ORDER; number: string }) => (
  <DownloadButton
    kind="outline"
    label={`Download ${paper} ${number}`}
    done={`The ${paper} is downloading.`}
    getFile={async () => ({
      file: await (order ? OF_ORDER[paper](order) : paperForAdmin(number)),
      name: fileNameOf(paper, number),
    })}
  >
    {`Download ${paper}`}
  </DownloadButton>
)
