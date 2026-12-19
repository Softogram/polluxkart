import type { Metadata } from 'next'
import { ForgotForm } from './ForgotForm'

export const metadata: Metadata = {
  title: 'Forgot your password?',
  description:
    'Choose a new password for your PolluxKart account with a link that we email to you.',
}

export default function ForgotPasswordPage() {
  return <ForgotForm />
}
