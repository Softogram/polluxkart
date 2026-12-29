import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { missingIn, missingOnPages } from '@/lib/tax-settings'
import { AdminFrame } from '../AdminFrame'
import { ContactForm } from './ContactForm'
import { DetailsForm } from './DetailsForm'
import { SignatureForm } from './SignatureForm'

export const metadata: Metadata = {
  title: 'Tax settings',
  description: `What every GST invoice of ${SHOP_NAME} says about the shop, the signature on it, and who sells on every page.`,
}

/** The shop as the tax office knows it, and as every page for shoppers names it. */
export default async function TaxSettingsPage() {
  let settings
  try {
    settings = await unwrap(serverApi.GET('/api/v1/admin/invoices/settings'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/tax-settings" />
  }

  const missing = missingIn(settings)
  const notShown = missingOnPages(settings)
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Tax settings</h1>
      <div className="max-w-xl space-y-2">
        <p>
          What every GST invoice says about the shop, as it stands on the GST certificate. GST is
          the tax on goods that the prices of the shop include. Every page of the shop shows the
          details too, with customer care and the grievance officer, as the law asks.
        </p>
        <p className="font-medium">
          {missing === null
            ? 'Everything that an invoice needs is here.'
            : `An invoice still needs ${missing}.`}
        </p>
        <p className="font-medium">
          {notShown === null
            ? 'Every page of the shop shows who sells.'
            : `The pages of the shop do not say who sells yet. They still need ${notShown}.`}
        </p>
      </div>
      <section aria-label="The details" className="space-y-4 rounded-lg border border-border p-4">
        <h2 className="text-lg font-semibold">The details</h2>
        <DetailsForm settings={settings} />
      </section>
      <section
        aria-label="Customer care and complaints"
        className="space-y-4 rounded-lg border border-border p-4"
      >
        <h2 className="text-lg font-semibold">Customer care and complaints</h2>
        <ContactForm contact={settings.contact} />
      </section>
      <section aria-label="The signature" className="space-y-4 rounded-lg border border-border p-4">
        <h2 className="text-lg font-semibold">The signature</h2>
        <SignatureForm signature={settings.signature} />
      </section>
    </AdminFrame>
  )
}
