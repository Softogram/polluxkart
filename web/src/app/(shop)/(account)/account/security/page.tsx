import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { SHOP_NAME } from '@/lib/shop'
import { ChangePasswordForm } from './ChangePasswordForm'
import { DeviceList } from './DeviceList'

export const metadata: Metadata = {
  title: 'Security',
  description: `See where you are signed in to ${SHOP_NAME}, and change your password.`,
}

export default async function SecurityPage() {
  let account
  let devices
  try {
    ;[account, { items: devices }] = await Promise.all([
      unwrap(serverApi.GET('/api/v1/me')),
      unwrap(serverApi.GET('/api/v1/me/sessions')),
    ])
  } catch (error) {
    return <PageFailed error={error} page="/account/security" />
  }

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">Security</h1>
      <DeviceList
        devices={devices.map(({ id, browser, current, signedInAt, lastUsedAt }) => ({
          id,
          name: browser ?? 'Unknown browser',
          current,
          signedIn: readableMoment(signedInAt),
          lastUsed: readableMoment(lastUsedAt),
        }))}
      />
      {account.hasPassword ? (
        <ChangePasswordForm />
      ) : (
        <section className="space-y-4">
          <h2 className="text-lg font-semibold">You sign in with Google</h2>
          <p>So your account has no password here, and needs none.</p>
          <p className="text-sm">
            Do you want one instead?{' '}
            <TextLink href="/forgot-password">Get a link by email</TextLink>
          </p>
        </section>
      )}
    </main>
  )
}
