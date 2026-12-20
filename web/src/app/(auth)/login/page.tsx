import type { Metadata } from 'next'
import { LoginForm } from './LoginForm'

export const metadata: Metadata = {
  title: 'Sign in',
  description: 'Sign in to PolluxKart to see your orders, addresses and invoices.',
}

export default function LoginPage() {
  return <LoginForm />
}
