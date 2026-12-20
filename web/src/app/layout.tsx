import type { Metadata } from 'next'
import { connection } from 'next/server'
import { fonts } from '@/styles/fonts'
import '@/styles/globals.css'

export const metadata: Metadata = { title: 'PolluxKart' }

export default async function RootLayout({ children }: { children: React.ReactNode }) {
  // Build every page when somebody asks for it. What the API said about the catalog is kept, see
  // catalogApi, so this is fast, and building the website needs no API.
  await connection()

  return (
    <html lang="en-IN" className={fonts}>
      <body>{children}</body>
    </html>
  )
}
