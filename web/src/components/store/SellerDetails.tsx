import type { ReactNode } from 'react'
import { LINK as TEXT_LINK } from '@/components/ui/TextLink'
import { STATES, readablePhone } from '@/lib/address'
import type { ShownSeller } from '@/lib/seller'

const LINK = `inline-flex min-h-11 max-w-full items-center wrap-anywhere ${TEXT_LINK}`

/**
 * Who sells, and where a shopper writes or calls with a question or a complaint. The Consumer Protection
 * (E-Commerce) Rules, 2020 ask every shop online to show it on its platform (rules 4(2) and 4(4)), so it stands
 * in the footer of every page for shoppers (#171), on a white card (#407). Admins type it in at /admin/tax-settings.
 */
export function SellerDetails({ seller }: { seller: ShownSeller }) {
  const { address, customerCare, grievanceOfficer } = seller
  return (
    <section
      aria-label="Who sells"
      className="grid gap-8 rounded-xl bg-card p-5 text-card-foreground shadow-sm sm:grid-cols-3 sm:p-8"
    >
      <Group heading="Who sells">
        <Row term="Legal name">{seller.legalName}</Row>
        <Row term="Registered address">
          <address className="not-italic">
            {/* Keyed by their place, because an admin may type the same words twice. */}
            {(
              [
                ['line1', address.line1],
                ['line2', address.line2],
                ['town', `${address.city} ${address.pincode}`],
                ['state', STATES[address.state]],
              ] as const
            )
              .filter(([, line]) => Boolean(line))
              .map(([place, line]) => (
                <span key={place} className="block">
                  {line}
                </span>
              ))}
          </address>
        </Row>
        <Row term="GSTIN">{seller.gstin}</Row>
      </Group>
      <Group heading="Customer care">
        <Row term="Email">
          <Email address={customerCare.email} />
        </Row>
        <Row term="Phone">
          <Phone number={customerCare.phone} />
        </Row>
      </Group>
      <Group heading="Grievance officer">
        <Row term="Name">{grievanceOfficer.name}</Row>
        <Row term="Designation">{grievanceOfficer.designation}</Row>
        <Row term="Email">
          <Email address={grievanceOfficer.email} />
        </Row>
        <Row term="Phone">
          <Phone number={grievanceOfficer.phone} />
        </Row>
      </Group>
    </section>
  )
}

function Group({ heading, children }: { heading: string; children: ReactNode }) {
  return (
    <div className="min-w-0">
      <h2 className="text-sm font-semibold">{heading}</h2>
      <dl className="mt-2 space-y-2 text-sm">{children}</dl>
    </div>
  )
}

function Row({ term, children }: { term: string; children: ReactNode }) {
  return (
    <div>
      <dt className="text-muted-foreground">{term}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  )
}

/** A tap opens the email app. */
function Email({ address }: { address: string }) {
  return (
    <a href={`mailto:${address}`} className={LINK}>
      {address}
    </a>
  )
}

/** A tap calls, also from a phone abroad. */
function Phone({ number }: { number: string }) {
  return (
    <a href={`tel:+91${number}`} className={LINK}>
      {readablePhone(number)}
    </a>
  )
}
