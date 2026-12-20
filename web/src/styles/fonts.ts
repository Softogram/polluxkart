import { Inter, Space_Grotesk } from 'next/font/google'

// Fetched from Google while building, and served by us. No visitor's browser asks Google.
const inter = Inter({ subsets: ['latin'], variable: '--font-inter' })
const spaceGrotesk = Space_Grotesk({ subsets: ['latin'], variable: '--font-space-grotesk' })

/** Belongs on <html>. */
export const fonts = `${inter.variable} ${spaceGrotesk.variable}`
