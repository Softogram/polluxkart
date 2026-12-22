import type { Metadata } from 'next'
import { explainCode } from '@/lib/api/explain'
import { SHOP_NAME } from '@/lib/shop'
import { pageAfterSignIn } from '@/lib/sign-in'
import { LoginForm } from './LoginForm'

export const metadata: Metadata = {
  title: 'Sign in',
  description: `Sign in to ${SHOP_NAME} to see your orders, addresses and invoices.`,
}

export default async function LoginPage({ searchParams }: PageProps<'/login'>) {
  const query = await searchParams
  // The API sends somebody here when signing in with Google did not work.
  const problem = one(query.problem)
  return (
    <LoginForm next={pageAfterSignIn(one(query.next))} problem={problem && explainCode(problem)} />
  )
}

/** An address can hold the same name twice. */
const one = (value: string | string[] | undefined) => (Array.isArray(value) ? value[0] : value)
