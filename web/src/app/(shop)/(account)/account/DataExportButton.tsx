'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { fileDayInIndia } from '@/lib/dates'
import { save } from '@/lib/download'
import { SHOP_NAME } from '@/lib/shop'

/** The shop's name as a file name holds it, such as my-shop. */
const SHOP = SHOP_NAME.toLowerCase().replaceAll(/[^a-z0-9]+/g, '-')

/**
 * A copy of everything the shop keeps about the shopper, as one file (#166). The server makes it when they
 * press, and keeps no copy. It is a POST, because each copy is written down, counts against the five of a
 * day, and is emailed to the account.
 */
export function DataExportButton() {
  const [pending, setPending] = useState(false)
  const [mistake, setMistake] = useState('')
  const [done, setDone] = useState(false)

  async function download() {
    setPending(true)
    setMistake('')
    setDone(false)
    try {
      const file = await unwrap(browserApi.POST('/api/v1/me/data-export'))
      const text = `${JSON.stringify(file, null, 2)}\n`
      save(
        new Blob([text], { type: 'application/json' }),
        `${SHOP}-my-data-${fileDayInIndia(file.madeAt)}.json`,
      )
      setDone(true)
    } catch (error) {
      setMistake(explain(error))
    } finally {
      setPending(false)
    }
  }

  return (
    <div className="space-y-3">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <p>
        You can download a copy of everything that {SHOP_NAME} keeps about you: your account,
        addresses, devices, cart, wishlist, orders, choices and the history of your account. We
        email you each time, and you can do it five times a day.
      </p>
      <Button kind="outline" pending={pending} onClick={() => void download()}>
        Download a copy of my data
      </Button>
      <p role="status" className="text-sm">
        {done && 'Your copy is downloading.'}
      </p>
    </div>
  )
}
