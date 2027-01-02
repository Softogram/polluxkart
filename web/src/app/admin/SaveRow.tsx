import { Button } from '@/components/ui/Button'

/**
 * "Save" under the last question of a rule (#428): teal, as wide as a phone, with the sentence beside it that says a
 * window asks first, and the news of a save in a status region that stands there before anything happens.
 */
export function SaveRow({
  pending,
  news,
  text = 'Save',
  line = 'You see the old and the new rule once more before it counts.',
}: {
  pending: boolean
  news: string
  text?: string
  line?: string | null
}) {
  return (
    <div className="space-y-2">
      <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:gap-4">
        <Button type="submit" size="phoneWide" pending={pending}>
          {text}
        </Button>
        {line && <p className="text-sm">{line}</p>}
      </div>
      <p role="status" className="text-sm empty:hidden">
        {news}
      </p>
    </div>
  )
}
