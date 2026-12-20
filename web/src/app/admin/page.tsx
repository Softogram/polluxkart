import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'

export const metadata: Metadata = {
  title: 'Admin',
  description: 'Products, stock and orders of PolluxKart, for the people who run it.',
}

/** The API guards everything that admins may do. This page only leads everybody to where they belong. */
export default async function AdminPage() {
  let account
  try {
    account = await unwrap(serverApi.GET('/api/v1/me'))
  } catch (error) {
    return <PageFailed error={error} page="/admin" />
  }
  if (account.role !== 'ADMIN') notFound()

  return (
    <main className="mx-auto max-w-2xl space-y-6 px-4 py-12">
      <h1 className="text-2xl font-bold">Admin</h1>
      <p>
        You are signed in as <strong className="break-words">{account.email}</strong>. There is
        nothing to do here yet.
      </p>
    </main>
  )
}
