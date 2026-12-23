import type { Metadata } from 'next'
import { SHOP_NAME } from '@/lib/shop'
import { RegisterForm } from './RegisterForm'

export const metadata: Metadata = {
  title: 'Create your account',
  description: `Create a ${SHOP_NAME} account to order, follow your orders and keep your GST invoices.`,
}

export default function RegisterPage() {
  return <RegisterForm />
}
