'use client'

import { useState } from 'react'
import { Button } from '@/components/ui/Button'
import { FormAlert } from '@/components/ui/Field'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { openAnew } from '@/lib/open-anew'

export function SignOutButton() {
  const [mistake, setMistake] = useState('')
  const [pending, setPending] = useState(false)

  async function signOut() {
    setPending(true)
    try {
      await unwrap(browserApi.POST('/api/v1/auth/logout'))
      await openAnew('/')
    } catch (error) {
      // They may be about to leave a computer that others use, so it must not look done.
      setMistake(`You are still signed in. ${explain(error)}`)
    } finally {
      setPending(false)
    }
  }

  return (
    <>
      {mistake && <FormAlert>{mistake}</FormAlert>}
      <Button kind="outline" pending={pending} onClick={() => void signOut()}>
        Sign out
      </Button>
    </>
  )
}
