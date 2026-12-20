import type { Metadata } from 'next'
import { ConfirmForm } from './ConfirmForm'

export const metadata: Metadata = {
  title: 'Confirm your email address',
  description: 'The last step to your PolluxKart account: confirm that the email address is yours.',
}

export default function VerifyEmailPage() {
  return <ConfirmForm />
}
