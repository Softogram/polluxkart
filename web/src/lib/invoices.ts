import { browserApi } from './api/browser'
import { unwrap } from './api/errors'

/** The PDF of the GST invoice of one of the shopper's own orders (#156). It is always the same file. */
export const invoiceOfOrder = (number: string): Promise<Blob> =>
  unwrap(
    browserApi.GET('/api/v1/orders/{number}/invoice', {
      params: { path: { number } },
      parseAs: 'blob',
    }),
  )

/** The PDF of the credit note that took this invoice back (#388). It is always the same file too. */
export const creditNoteOfOrder = (number: string): Promise<Blob> =>
  unwrap(
    browserApi.GET('/api/v1/orders/{number}/credit-note', {
      params: { path: { number } },
      parseAs: 'blob',
    }),
  )

/**
 * The PDF of the delivery challan with which the replacement of this order left (#435). It is always the same file
 * too.
 */
export const challanOfOrder = (number: string): Promise<Blob> =>
  unwrap(
    browserApi.GET('/api/v1/orders/{number}/delivery-challan', {
      params: { path: { number } },
      parseAs: 'blob',
    }),
  )

/**
 * The PDF of any invoice, credit note or delivery challan, for admins. Its number, such as PK/26-27/000123,
 * CN/26-27/000012 or DC/26-27/000001, is three parts of the address.
 */
export function paperForAdmin(number: string): Promise<Blob> {
  const [prefix = '', year = '', running = ''] = number.split('/')
  return unwrap(
    browserApi.GET('/api/v1/admin/invoices/{prefix}/{year}/{running}/pdf', {
      params: { path: { prefix, year, running } },
      parseAs: 'blob',
    }),
  )
}

/** As the API names the file too. No file name holds a slash. */
export const fileNameOf = (paper: 'invoice' | 'credit note' | 'delivery challan', number: string) =>
  `${paper} ${number}.pdf`.replaceAll(/[ /]/g, '-')
