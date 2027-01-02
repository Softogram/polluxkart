import { CircleAlert, CircleCheck } from 'lucide-react'
import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { STATES } from '@/lib/address'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { addressOfSignature } from '@/lib/api/signature'
import { SHOP_NAME } from '@/lib/shop'
import { missingIn, missingOnPages, type TaxSettings } from '@/lib/tax-settings'
import { AdminFrame } from '../AdminFrame'
import { Columns, Reads, Slip } from '../Look'
import { PageTitle } from '../PageTitle'
import { ContactForm } from './ContactForm'
import { DetailsForm } from './DetailsForm'
import { Part } from './Part'
import { SignatureForm } from './SignatureForm'

export const metadata: Metadata = {
  title: 'Tax settings',
  description: `What every GST invoice of ${SHOP_NAME} says about the shop, the signature on it, and who sells on every page.`,
}

/**
 * The shop as the tax office knows it, and as every page for shoppers names it (look B of #427): whether invoices
 * and pages have what they need, one part for each thing with what is there now and "Change", and at the right the
 * top of an invoice and the foot of the shop's pages.
 */
export default async function TaxSettingsPage() {
  let settings
  try {
    settings = await unwrap(serverApi.GET('/api/v1/admin/invoices/settings'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/tax-settings" />
  }

  const missing = missingIn(settings)
  const notShown = missingOnPages(settings)
  const { contact, signature } = settings
  return (
    <AdminFrame>
      <PageTitle
        title="Tax settings"
        line="Who sells, as it stands on the GST certificate. GST is the tax that your prices include."
      />
      <ul
        aria-label="What is missing"
        className="flex flex-col gap-3 rounded-xl bg-secondary p-4 text-sm font-medium text-secondary-foreground lg:flex-row lg:gap-8"
      >
        <Fact isMet={missing === null}>
          {missing === null
            ? 'Everything that an invoice needs is here.'
            : `An invoice still needs ${missing}.`}
        </Fact>
        <Fact isMet={notShown === null}>
          {notShown === null
            ? 'Every page of the shop shows who sells.'
            : `The pages of the shop do not say who sells yet. They still need ${notShown}.`}
        </Fact>
      </ul>
      <Columns
        side={
          <>
            <Reads title="The top of an invoice">
              <Slip>
                <InvoiceTop settings={settings} />
              </Slip>
            </Reads>
            <Reads title="Below every page of the shop">
              <Slip>
                <PageFoot settings={settings} />
              </Slip>
            </Reads>
          </>
        }
      >
        <Part
          title="On every invoice"
          startsOpen={settings.legalName == null}
          now={<Details settings={settings} />}
        >
          <DetailsForm settings={settings} />
        </Part>
        <Part
          title="Customer care and complaints"
          startsOpen={contact.supportEmail == null}
          now={<Contact settings={settings} />}
        >
          <ContactForm contact={contact} />
        </Part>
        <Part
          title="The signature"
          startsOpen={signature.sha256 == null}
          now={
            <div className="space-y-3 text-sm">
              <Signature sha256={signature.sha256} />
              <p>Only admins see it here, and shoppers only on their invoices.</p>
            </div>
          }
        >
          <SignatureForm signature={signature} />
        </Part>
      </Columns>
    </AdminFrame>
  )
}

function Fact({ isMet, children }: { isMet: boolean; children: string }) {
  const Icon = isMet ? CircleCheck : CircleAlert
  return (
    <li className="flex items-start gap-2">
      <Icon aria-hidden className="mt-0.5 size-4 shrink-0" />
      {children}
    </li>
  )
}

/** The rows of a part, a term at the left and its value at the right; one below the other on a phone. */
function Rows({ rows }: { rows: [string, string][] }) {
  return (
    <dl className="grid gap-x-6 gap-y-2 text-sm lg:grid-cols-4">
      {rows.map(([term, value]) => (
        <div key={term} className="contents">
          <dt className="font-medium">{term}</dt>
          <dd className="break-words lg:col-span-3">{value}</dd>
        </div>
      ))}
    </dl>
  )
}

const addressOf = ({ addressLine1, addressLine2, city, pincode }: TaxSettings): string[] =>
  [addressLine1, addressLine2, [city, pincode].filter(Boolean).join(' ')].filter(
    (line): line is string => Boolean(line),
  )

function Details({ settings }: { settings: TaxSettings }) {
  return (
    <Rows
      rows={[
        ['Legal name', settings.legalName ?? ''],
        ['GSTIN', settings.gstin ?? ''],
        ['Registered in', `${STATES[settings.state]}. It decides the tax of every new order.`],
        ['Address', addressOf(settings).join(', ')],
        ['Invoice prefix', `${settings.invoicePrefix ?? ''}, for the whole financial year`],
      ]}
    />
  )
}

function Contact({ settings: { contact } }: { settings: TaxSettings }) {
  return (
    <Rows
      rows={[
        ['Customer care email', contact.supportEmail ?? ''],
        ['Customer care mobile number', contact.supportPhone ?? ''],
        [
          'Grievance officer',
          [contact.grievanceOfficerName, contact.grievanceOfficerDesignation]
            .filter(Boolean)
            .join(', '),
        ],
      ]}
    />
  )
}

function Signature({ sha256 }: { sha256: string | null | undefined }) {
  if (sha256 == null) return <p>There is no signature yet.</p>
  return (
    // Never next/image, which would keep a copy that everybody could open.
    // eslint-disable-next-line @next/next/no-img-element
    <img
      src={addressOfSignature(sha256)}
      alt="The signature that invoices carry"
      className="max-h-24 max-w-full rounded-md border border-border bg-background p-2"
    />
  )
}

function InvoiceTop({ settings }: { settings: TaxSettings }) {
  if (settings.legalName == null) return <p>Nothing yet: an invoice needs the details first.</p>
  return (
    <>
      <p className="font-semibold break-words">{settings.legalName}</p>
      <p>
        {[...addressOf(settings), STATES[settings.state]].map((line) => (
          <span key={line} className="block break-words">
            {line}
          </span>
        ))}
      </p>
      <p>{`GSTIN ${settings.gstin ?? ''}`}</p>
      <p className="border-t border-border pt-2 font-semibold">
        {`Invoice numbers begin with ${settings.invoicePrefix ?? ''}/`}
      </p>
      {settings.signature.sha256 != null && (
        // eslint-disable-next-line @next/next/no-img-element
        <img
          src={addressOfSignature(settings.signature.sha256)}
          alt=""
          className="max-h-12 max-w-full"
        />
      )}
    </>
  )
}

function PageFoot({ settings }: { settings: TaxSettings }) {
  const notShown = missingOnPages(settings)
  if (notShown !== null) return <p>{`Nothing yet: the pages still need ${notShown}.`}</p>
  const { contact } = settings
  return (
    <>
      <p className="font-semibold">Customer care</p>
      <p>
        <span className="block break-words">{contact.supportEmail}</span>
        <span className="block">{contact.supportPhone}</span>
      </p>
      <p className="font-semibold">Grievance officer</p>
      <p className="break-words">
        {[contact.grievanceOfficerName, contact.grievanceOfficerDesignation].join(', ')}
      </p>
    </>
  )
}
