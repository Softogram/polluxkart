'use client'

import { SHOP_NAME } from '@/lib/shop'
import { fonts } from '@/styles/fonts'
import '@/styles/globals.css'
import ErrorPage from './error'

/** For when the frame around every page broke, so this one brings its own. */
export default function GlobalError(props: Parameters<typeof ErrorPage>[0]) {
  return (
    <html lang="en-IN" className={fonts}>
      <title>{SHOP_NAME}</title>
      <body>
        <ErrorPage {...props} />
      </body>
    </html>
  )
}
