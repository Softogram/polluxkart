import type { Metadata } from 'next'
import { notFound } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame, AREAS } from './AdminFrame'

export const metadata: Metadata = {
  title: 'Admin',
  description: `Products, stock and orders of ${SHOP_NAME}, for the people who run it.`,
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
    <AdminFrame>
      <h1 className="text-2xl font-bold">Admin</h1>
      <p>
        You are signed in as <strong className="break-words">{account.email}</strong>.
      </p>
      <ul className="grid gap-4 md:grid-cols-2">
        {AREAS.map(({ href, name, about }) => (
          <li key={href} className="space-y-2 rounded-lg border border-border p-4">
            <p className="font-medium">
              <TextLink href={href}>{name}</TextLink>
            </p>
            <p className="text-sm">{about}</p>
          </li>
        ))}
      </ul>
    </AdminFrame>
  )
}
