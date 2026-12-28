'use client'

import { LoaderCircle } from 'lucide-react'
import { useRef, useState, useSyncExternalStore, type ComponentProps, type ReactNode } from 'react'
import { explain } from '@/lib/api/explain'
import { save } from '@/lib/download'
import { Button } from './Button'
import { FormAlert } from './Field'

interface Props {
  /** Asks the API for the file. The name is the one under which the browser saves it. */
  getFile: () => Promise<{ file: Blob; name: string }>
  /** What a screen reader says, when the words on the button are not enough to tell it from others. */
  label?: string
  /** Such as "The invoice is downloading." */
  done: string
  kind?: ComponentProps<typeof Button>['kind']
  children: ReactNode
}

/**
 * Downloads a file of the API. It is a button and not a link, because a link would show a page of code when the file
 * cannot be fetched, and this says it in words.
 */
export function DownloadButton({ getFile, label, done, kind, children }: Props) {
  const [isBusy, setBusy] = useState(false)
  const [mistake, setMistake] = useState('')
  const [isDone, setDone] = useState(false)
  // A second press while the first is worked on does nothing, also before the page shows that it is busy.
  const busy = useRef(false)
  // Without our script, a press would do nothing.
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )

  async function download() {
    if (busy.current || !canPress) return
    busy.current = true
    setBusy(true)
    setMistake('')
    setDone(false)
    try {
      const { file, name } = await getFile()
      save(file, name)
      setDone(true)
    } catch (error) {
      setMistake(explain(error))
    } finally {
      busy.current = false
      setBusy(false)
    }
  }

  return (
    <div className="space-y-2">
      {mistake && <FormAlert>{mistake}</FormAlert>}
      {/* Not disabled while busy, which would take the focus away from the button. */}
      <Button
        kind={kind}
        aria-label={label}
        aria-disabled={isBusy || !canPress || undefined}
        aria-busy={isBusy || undefined}
        onClick={() => void download()}
      >
        {isBusy && <LoaderCircle aria-hidden className="animate-spin" />}
        {children}
      </Button>
      <p role="status" className="text-sm">
        {isDone && done}
      </p>
    </div>
  )
}

const nothingToWatch = () => () => {}
