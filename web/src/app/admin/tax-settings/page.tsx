import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { missingIn } from '@/lib/tax-settings'
import { AdminFrame } from '../AdminFrame'
import { DetailsForm } from './DetailsForm'
import { SignatureForm } from './SignatureForm'

export const metadata: Metadata = {
  title: 'Tax settings',
  description: `What every GST invoice of ${SHOP_NAME} says about the shop, and the signature on it.`,
}

/** The shop as the tax office knows it. */
export default async function TaxSettingsPage() {
  let settings
  try {
    settings = await unwrap(serverApi.GET('/api/v1/admin/invoices/settings'))
  } catch (error) {
    return <PageFailed error={error} page="/admin/tax-settings" />
  }

  const missing = missingIn(settings)
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">Tax settings</h1>
      <div className="max-w-xl space-y-2">
        <p>
          What every GST invoice says about the shop, as it stands on the GST certificate. GST is
          the tax on goods that the prices of the shop include.
        </p>
        <p className="font-medium">
          {missing === null
            ? 'Everything that an invoice needs is here.'
            : `An invoice still needs ${missing}.`}
        </p>
      </div>
      <section aria-label="The details" className="space-y-4 rounded-lg border border-border p-4">
        <h2 className="text-lg font-semibold">The details</h2>
        <DetailsForm settings={settings} />
      </section>
      <section aria-label="The signature" className="space-y-4 rounded-lg border border-border p-4">
        <h2 className="text-lg font-semibold">The signature</h2>
        <SignatureForm signature={settings.signature} />
      </section>
    </AdminFrame>
  )
}
