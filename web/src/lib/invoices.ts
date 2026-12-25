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

/** The PDF of any invoice, for admins. Its number, such as PK/26-27/000123, is three parts of the address. */
export function invoiceForAdmin(number: string): Promise<Blob> {
  const [prefix = '', year = '', running = ''] = number.split('/')
  return unwrap(
    browserApi.GET('/api/v1/admin/invoices/{prefix}/{year}/{running}/pdf', {
      params: { path: { prefix, year, running } },
      parseAs: 'blob',
    }),
  )
}

/** As the API names the file too. No file name holds a slash. */
export const fileNameOf = (invoice: string) => `invoice-${invoice.replaceAll('/', '-')}.pdf`
