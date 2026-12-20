'use client'

import { Search } from 'lucide-react'
import Form from 'next/form'
import { usePathname, useSearchParams } from 'next/navigation'
import { Button } from '@/components/ui/Button'
import { Input } from '@/components/ui/Field'
import { LONGEST_SEARCH, searchedText } from '@/lib/search'

/** Leads to /search, also without JavaScript. It begins anew, so no filter of the last search stays. */
export function SearchBox() {
  const typed = useSearchParams().get('q')
  const text = usePathname() === '/search' ? searchedText(typed) : ''
  return (
    <Form key={text} action="/search" role="search" className="flex gap-2">
      <div className="grow">
        <Input
          type="search"
          name="q"
          aria-label="Search for a product, a brand or a model number"
          placeholder="Name or model number"
          defaultValue={text}
          maxLength={LONGEST_SEARCH}
          required
        />
      </div>
      <Button type="submit">
        <Search aria-hidden />
        <span className="sr-only sm:not-sr-only">Search</span>
      </Button>
    </Form>
  )
}
