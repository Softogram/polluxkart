import type { Metadata } from 'next'
import { NewPasswordForm } from './NewPasswordForm'

export const metadata: Metadata = {
  title: 'Choose a new password',
  description: 'Choose a new password for your PolluxKart account.',
}

export default function ResetPasswordPage() {
  return <NewPasswordForm />
}
