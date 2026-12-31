import { CalendarDays, ReceiptIndianRupee } from 'lucide-react'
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
import { SidePanel } from '@/components/store/SidePanel'
import { Badge } from '@/components/ui/Badge'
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
import { PageTitle } from '../../PageTitle'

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
      <PageTitle
        title="Invoices"
        line="Each shipped order has one GST invoice. Nobody can change or delete one."
        aside={<ForTheAccountant />}
      />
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
            The numbers of a financial year, from April to March, have no gap. When an order comes
            back, a credit note takes its whole invoice back. When its goods are replaced, a
            delivery challan goes with the new ones.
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
              <Cards invoices={items} />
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

/** The export for GSTR-1, also without an invoice: a return is filed for a month without sales too (#158). */
function ForTheAccountant() {
  return (
    <div className="space-y-1 rounded-xl bg-secondary p-4 text-secondary-foreground lg:max-w-xs">
      <p className="font-semibold">
        <TextLink href="/admin/invoices/gstr-1">Numbers for your accountant</TextLink>
      </p>
      <p className="text-sm">A month or a quarter, in one file, for GSTR-1.</p>
    </div>
  )
}

/** The number always, and the days beside it on a laptop, behind "Days" on a phone. */
function Filters({ filters }: { filters: URLSearchParams }) {
  const days = ['from', 'to'].filter((name) => filters.has(name)).length
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/invoices"
      role="search"
      className="flex flex-wrap items-end gap-3"
    >
      <div className="min-w-40 grow basis-56 lg:max-w-sm">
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
      </div>
      <div className="lg:hidden">
        <Button type="submit" kind="outline">
          Search
        </Button>
      </div>
      {/* On a laptop the days stand beside the number. */}
      <div className="lg:grow">
        <SidePanel
          title="Days"
          button={
            <>
              <CalendarDays aria-hidden />
              {days === 0 ? 'Days' : `Days (${days})`}
            </>
          }
          kind="outline"
          side="right"
          width="wide"
          staysOnLaptop
          titleOnPhoneOnly
        >
          <div className="grid items-end gap-4 lg:grid-cols-3">
            <Field label="From">
              {(field) => (
                <Input
                  {...field}
                  type="date"
                  name="from"
                  defaultValue={filters.get('from') ?? ''}
                />
              )}
            </Field>
            <Field label="Until">
              {(field) => (
                <Input {...field} type="date" name="to" defaultValue={filters.get('to') ?? ''} />
              )}
            </Field>
            <div className="hidden lg:block">
              <Button type="submit" kind="outline">
                Search
              </Button>
            </div>
            <div className="pt-2 lg:hidden">
              <Button type="submit" size="wide">
                Show the invoices
              </Button>
            </div>
          </div>
        </SidePanel>
      </div>
    </Form>
  )
}

const HEADS = ['Invoice', 'Issued', 'Order', 'Place of supply']

/**
 * On a laptop: a row for each invoice, and under it a row for the credit note that took it back and for the challan
 * that sent its goods again, each with its sentence and its PDF.
 */
function Table({ invoices }: { invoices: ListedInvoice[] }) {
  return (
    <table className="hidden w-full text-sm lg:table">
      <caption className="sr-only">Invoices, the newest first</caption>
      <thead className="sticky top-0 bg-background">
        <tr className="border-b border-border text-left">
          {HEADS.map((head) => (
            <th key={head} scope="col" className="py-2 pr-4 font-semibold">
              {head}
            </th>
          ))}
          <th scope="col" className="py-2 pr-4 text-right font-semibold">
            Total
          </th>
          <th scope="col" className="py-2 pr-4 text-right font-semibold">
            GST
          </th>
          <th scope="col" className="py-2 font-semibold">
            PDF
          </th>
        </tr>
      </thead>
      {invoices.map((invoice) => (
        <tbody key={invoice.number} className="border-b border-border">
          <tr>
            <td className="py-3 pr-4 align-top font-semibold whitespace-nowrap">
              {invoice.number}
            </td>
            <td className="py-3 pr-4 align-top">{readableMoment(invoice.issuedAt)}</td>
            <td className="py-3 pr-4 align-top whitespace-nowrap">
              <OrderLink invoice={invoice} />
            </td>
            <td className="py-3 pr-4 align-top">{STATES[invoice.placeOfSupply]}</td>
            <td className="py-3 pr-4 text-right align-top font-semibold whitespace-nowrap tabular-nums">
              {formatPaise(invoice.totalPaise)}
            </td>
            <td className="py-3 pr-4 text-right align-top whitespace-nowrap tabular-nums">
              {formatPaise(invoice.gstPaise)}
            </td>
            <td className="py-3 align-top">
              <DownloadInvoice invoice={invoice.number} />
            </td>
          </tr>
          {invoice.creditNote && (
            <tr>
              <td colSpan={HEADS.length + 3} className="pb-3">
                <TakenBack creditNote={invoice.creditNote} />
              </td>
            </tr>
          )}
          {invoice.challan && (
            <tr>
              <td colSpan={HEADS.length + 3} className="pb-3">
                <SentAgain challan={invoice.challan} />
              </td>
            </tr>
          )}
        </tbody>
      ))}
    </table>
  )
}

/** On a phone: a card for each invoice, with the same buttons. */
function Cards({ invoices }: { invoices: ListedInvoice[] }) {
  return (
    <ul aria-label="Invoices, the newest first" className="space-y-3 lg:hidden">
      {invoices.map((invoice) => (
        <li
          key={invoice.number}
          className="space-y-2 rounded-xl border border-border bg-card p-4 text-sm"
        >
          <p className="flex flex-wrap items-baseline justify-between gap-x-3">
            <span className="font-semibold break-all">{invoice.number}</span>
            <span className="font-semibold whitespace-nowrap tabular-nums">
              {formatPaise(invoice.totalPaise)}
            </span>
          </p>
          <p className="text-muted-foreground">
            {`${readableMoment(invoice.issuedAt)} · to ${STATES[invoice.placeOfSupply]} · GST ${formatPaise(invoice.gstPaise)}`}
          </p>
          <OrderLink invoice={invoice} />
          <DownloadInvoice invoice={invoice.number} />
          {invoice.creditNote && <TakenBack creditNote={invoice.creditNote} />}
          {invoice.challan && <SentAgain challan={invoice.challan} />}
        </li>
      ))}
    </ul>
  )
}

function OrderLink({ invoice }: { invoice: ListedInvoice }) {
  return (
    <TextLink
      href={`/admin/orders/${encodeURIComponent(invoice.orderNumber)}` as Route}
      standsAlone
    >
      {`Order ${invoice.orderNumber}`}
    </TextLink>
  )
}

const WHY = {
  SENT_BACK: 'because the parcel came back',
  RETURNED: 'because the shopper returned the order',
} satisfies Record<CreditNote['reason'], string>

function TakenBack({ creditNote }: { creditNote: CreditNote }) {
  return (
    <div className="space-y-2 border-l-2 border-border pl-3">
      <Badge kind="secondary">Taken back</Badge>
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
    </div>
  )
}

/** A replacement is no sale, so the challan charges nothing and takes nothing back. */
function SentAgain({ challan }: { challan: Challan }) {
  return (
    <div className="space-y-2 border-l-2 border-border pl-3">
      <Badge kind="secondary">Sent again</Badge>
      <p>
        {`Goods sent again free of charge with delivery challan ${challan.number} on ${readableDay(challan.issuedAt)}.`}
      </p>
      <DownloadChallan challan={challan.number} />
    </div>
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
