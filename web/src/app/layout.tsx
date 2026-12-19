import type { Metadata } from 'next'
import '@/styles/globals.css'

export const metadata: Metadata = { title: 'PolluxKart' }

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en-IN">
      <body>{children}</body>
    </html>
  )
}
