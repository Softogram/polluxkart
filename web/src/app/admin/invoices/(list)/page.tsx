import { ReceiptIndianRupee } from 'lucide-react'
import type { Metadata, Route } from 'next'
import Form from 'next/form'
import {
  DownloadChallan,
  DownloadCreditNote,
  DownloadInvoice,
} from '@/components/orders/DownloadInvoice'
import type { ChosenFilter } from '@/components/states/ChosenFilters'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { Button } from '@/components/ui/Button'
import { Field, Input } from '@/components/ui/Field'
import { Pages } from '@/components/ui/Pages'
import { TextLink } from '@/components/ui/TextLink'
import { STATES } from '@/lib/address'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { serverApi } from '@/lib/api/server'
import { dayInWords } from '@/lib/coupons'
import { readableDay, readableMoment } from '@/lib/dates'
import { filtersIn } from '@/lib/filters'
import { formatPaise } from '@/lib/format'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../../AdminFrame'

export const metadata: Metadata = {
  title: 'Invoices',
  description: `Every GST invoice that ${SHOP_NAME} issued, and what took one back, for the people who look after the shop.`,
}

export type ListedInvoice = components['schemas']['AdminInvoiceListedView']
type CreditNote = NonNullable<ListedInvoice['creditNote']>
type Challan = NonNullable<ListedInvoice['challan']>

/**
 * Every issued invoice, the newest first (#155), each with its PDF (#156), with the credit note that took it back
 * (#157) and the PDF of that one (#388), and with the delivery challan that sent its goods again and its PDF (#434).
 * Nobody can change one.
 */
export default async function InvoicesPage({ searchParams }: PageProps<'/admin/invoices'>) {
  const filters = filtersIn(await searchParams, { number: '', from: '', to: '', page: '1' })
  let found
  try {
    found = await unwrap(
      serverApi.GET('/api/v1/admin/invoices', {
        params: {
          query: {
            number: filters.get('number') ?? undefined,
            from: filters.get('from') ?? undefined,
            to: filters.get('to') ?? undefined,
            page: Number(filters.get('page') ?? 1),
          },
        },
      }),
    )
  } catch (error) {
    return (
      <PageFailed
        error={error}
        page={filters.size === 0 ? '/admin/invoices' : `/admin/invoices?${filters}`}
      />
    )
  }

  const { items, totalItems } = found
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Invoices</h1>
      {/* Also without an invoice: a return is filed for a month without sales too. */}
      <p className="text-sm">
        <TextLink href="/admin/invoices/gstr-1">Numbers for your accountant (GSTR-1)</TextLink>
      </p>
      {totalItems === 0 && filters.size === 0 ? (
        <Empty
          icon={ReceiptIndianRupee}
          title="No invoice yet"
          next={{ href: '/admin/orders', text: 'To the orders' }}
        >
          An order gets its GST invoice when it is shipped, and it shows up here.
        </Empty>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            Each shipped order has one GST invoice. Nobody can change or delete one, and the numbers
            of a financial year, from April to March, have no gap. When an order comes back, a
            credit note takes its whole invoice back. When its goods are replaced, a delivery
            challan goes with the new ones.
          </p>
          <Filters filters={filters} />
          {items.length === 0 ? (
            <NoMatches filters={inWords(filters)} withoutFilters="/admin/invoices" />
          ) : (
            <>
              <p className="text-sm text-muted-foreground">
                {`${totalItems === 1 ? 'One invoice' : `${totalItems.toLocaleString('en-IN')} invoices`}, the newest first`}
              </p>
              <Table invoices={items} />
              <Pages
                page={found.page}
                last={found.totalPages}
                addressOf={(page) => pageWith(filters, 'page', String(page))}
              />
            </>
          )}
        </>
      )}
    </AdminFrame>
  )
}

function Filters({ filters }: { filters: URLSearchParams }) {
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/invoices"
      role="search"
      className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-4"
    >
      <Field label="Invoice, credit note or challan number">
        {(field) => (
          <Input
            {...field}
            type="search"
            name="number"
            maxLength={20}
            autoComplete="off"
            defaultValue={filters.get('number') ?? ''}
          />
        )}
      </Field>
      <Field label="From">
        {(field) => (
          <Input {...field} type="date" name="from" defaultValue={filters.get('from') ?? ''} />
        )}
      </Field>
      <Field label="Until">
        {(field) => (
          <Input {...field} type="date" name="to" defaultValue={filters.get('to') ?? ''} />
        )}
      </Field>
      <Button type="submit" kind="outline">
        Search
      </Button>
    </Form>
  )
}

/** Two columns, so that the list fits a phone: which invoice it is, and what it is over. */
function Table({ invoices }: { invoices: ListedInvoice[] }) {
  return (
    <table className="w-full text-sm">
      <caption className="sr-only">Invoices, the newest first</caption>
      <thead className="sticky top-0 bg-background">
        <tr className="border-b border-border text-left">
          <th scope="col" className="py-2 pr-4 font-medium">
            Invoice
          </th>
          <th scope="col" className="py-2 text-right font-medium">
            Total
          </th>
        </tr>
      </thead>
      <tbody className="divide-y divide-border">
        {invoices.map((invoice) => (
          <tr key={invoice.number}>
            <td className="space-y-1 py-3 pr-4 align-top wrap-anywhere">
              <p className="font-semibold">{invoice.number}</p>
              <p className="text-muted-foreground">
                {`${readableMoment(invoice.issuedAt)} · to ${STATES[invoice.placeOfSupply]}`}
              </p>
              <TextLink
                href={`/admin/orders/${encodeURIComponent(invoice.orderNumber)}` as Route}
                standsAlone
              >
                {`Order ${invoice.orderNumber}`}
              </TextLink>
              <DownloadInvoice invoice={invoice.number} />
              {invoice.creditNote && <TakenBack creditNote={invoice.creditNote} />}
              {invoice.challan && <SentAgain challan={invoice.challan} />}
            </td>
            <td className="py-3 text-right align-top whitespace-nowrap">
              <p className="font-semibold tabular-nums">{formatPaise(invoice.totalPaise)}</p>
              <p className="text-muted-foreground tabular-nums">
                {`GST ${formatPaise(invoice.gstPaise)}`}
              </p>
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

const WHY = {
  SENT_BACK: 'because the parcel came back',
  RETURNED: 'because the shopper returned the order',
} satisfies Record<CreditNote['reason'], string>

function TakenBack({ creditNote }: { creditNote: CreditNote }) {
  return (
    <>
      <p>
        {`Taken back by credit note ${creditNote.number} on ${readableDay(creditNote.issuedAt)}, ${WHY[creditNote.reason]}.`}
      </p>
      {creditNote.late && (
        <p>
          This was after 30 November, the last day on which the law lets it lower the tax. Please
          ask your accountant.
        </p>
      )}
      <DownloadCreditNote creditNote={creditNote.number} />
    </>
  )
}

/** A replacement is no sale, so the challan charges nothing and takes nothing back. */
function SentAgain({ challan }: { challan: Challan }) {
  return (
    <>
      <p>
        {`Goods sent again free of charge with delivery challan ${challan.number} on ${readableDay(challan.issuedAt)}.`}
      </p>
      <DownloadChallan challan={challan.number} />
    </>
  )
}

/** The same list with another value of one filter, or without it. Another filter begins at the first page. */
function pageWith(filters: URLSearchParams, name: string, value?: string): Route {
  const others = [...filters].filter(
    ([other]) => other !== name && (name === 'page' || other !== 'page'),
  )
  const kept = value === undefined || (name === 'page' && value === '1') ? [] : [[name, value]]
  const address = new URLSearchParams([...others, ...kept])
  return address.size === 0 ? '/admin/invoices' : `/admin/invoices?${address}`
}

function inWords(filters: URLSearchParams): ChosenFilter[] {
  const words: Record<string, (value: string) => string> = {
    number: (number) => `Number with ${number}`,
    from: (day) => `From ${dayInWords(day)}`,
    to: (day) => `Until ${dayInWords(day)}`,
    page: (page) => `Page ${page}`,
  }
  return Object.entries(words).flatMap(([name, textOf]) => {
    const value = filters.get(name)
    return value === null ? [] : { text: textOf(value), without: pageWith(filters, name) }
  })
}
