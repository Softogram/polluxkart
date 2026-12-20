'use client'

import { fonts } from '@/styles/fonts'
import '@/styles/globals.css'
import ErrorPage from './error'

/** For when the frame around every page broke, so this one brings its own. */
export default function GlobalError(props: Parameters<typeof ErrorPage>[0]) {
  return (
    <html lang="en-IN" className={fonts}>
      <title>PolluxKart</title>
      <body>
        <ErrorPage {...props} />
      </body>
    </html>
  )
}
