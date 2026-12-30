'use client'

import { DownloadButton } from '@/components/ui/DownloadButton'
import {
  challanOfOrder,
  creditNoteOfOrder,
  fileNameOf,
  invoiceOfOrder,
  paperForAdmin,
} from '@/lib/invoices'

interface OfOrder {
  /** The shopper's own order that it belongs to. Without it, an admin asks, by the number of the paper. */
  order?: string
}

/** Downloads the PDF of a GST invoice (#156). Its number is such as PK/26-27/000123. */
export const DownloadInvoice = ({ invoice, order }: OfOrder & { invoice: string }) => (
  <Download
    paper="invoice"
    number={invoice}
    ofOrder={order === undefined ? undefined : () => invoiceOfOrder(order)}
  />
)

/** Downloads the PDF of the credit note that took an invoice back (#388). Its number is such as CN/26-27/000012. */
export const DownloadCreditNote = ({ creditNote, order }: OfOrder & { creditNote: string }) => (
  <Download
    paper="credit note"
    number={creditNote}
    ofOrder={order === undefined ? undefined : () => creditNoteOfOrder(order)}
  />
)

/**
 * Downloads the PDF of the delivery challan that sent the goods of an invoice again (#434), with the replacement of
 * the order (#435). Its number is such as DC/26-27/000001.
 */
export const DownloadChallan = ({ challan, order }: OfOrder & { challan: string }) => (
  <Download
    paper="delivery challan"
    number={challan}
    ofOrder={order === undefined ? undefined : () => challanOfOrder(order)}
  />
)

const Download = ({
  paper,
  number,
  ofOrder,
}: {
  paper: Parameters<typeof fileNameOf>[0]
  number: string
  /** How the shopper gets it, by their order. Without it, an admin asks by the number. */
  ofOrder?: () => Promise<Blob>
}) => (
  <DownloadButton
    kind="outline"
    label={`Download ${paper} ${number}`}
    done={`The ${paper} is downloading.`}
    getFile={async () => ({
      file: await (ofOrder ? ofOrder() : paperForAdmin(number)),
      name: fileNameOf(paper, number),
    })}
  >
    {`Download ${paper}`}
  </DownloadButton>
)
