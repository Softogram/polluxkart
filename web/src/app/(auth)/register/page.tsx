import type { Metadata } from 'next'
import { RegisterForm } from './RegisterForm'

export const metadata: Metadata = {
  title: 'Create your account',
  description:
    'Create a PolluxKart account to order, follow your orders and keep your GST invoices.',
}

export default function RegisterPage() {
  return <RegisterForm />
}
