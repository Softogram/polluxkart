import type { Metadata } from 'next'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableMoment } from '@/lib/dates'
import { ChangePasswordForm } from './ChangePasswordForm'
import { DeviceList } from './DeviceList'

export const metadata: Metadata = {
  title: 'Security',
  description: 'See where you are signed in to PolluxKart, and change your password.',
}

export default async function SecurityPage() {
  let devices
  try {
    devices = (await unwrap(serverApi.GET('/api/v1/me/sessions'))).items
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
      <ChangePasswordForm />
    </main>
  )
}
