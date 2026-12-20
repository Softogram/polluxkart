import type { Metadata } from 'next'
import { fonts } from '@/styles/fonts'
import '@/styles/globals.css'

export const metadata: Metadata = { title: 'PolluxKart' }

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en-IN" className={fonts}>
      <body>{children}</body>
    </html>
  )
}
