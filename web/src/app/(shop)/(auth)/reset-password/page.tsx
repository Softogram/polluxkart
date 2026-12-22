import type { Metadata } from 'next'
import { SHOP_NAME } from '@/lib/shop'
import { NewPasswordForm } from './NewPasswordForm'

export const metadata: Metadata = {
  title: 'Choose a new password',
  description: `Choose a new password for your ${SHOP_NAME} account.`,
}

export default function ResetPasswordPage() {
  return <NewPasswordForm />
}
