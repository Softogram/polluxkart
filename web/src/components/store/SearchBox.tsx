import { Search } from 'lucide-react'
import Form from 'next/form'
import { Button } from '@/components/ui/Button'
import { Input } from '@/components/ui/Field'

/** As much as the API reads. */
export const LONGEST_SEARCH = 100

/** Leads to /search, also without JavaScript. It begins anew, so no filter of the last search stays. */
export function SearchBox({ text = '' }: { text?: string }) {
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
        Search
      </Button>
    </Form>
  )
}
