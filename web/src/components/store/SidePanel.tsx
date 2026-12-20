'use client'

import { X } from 'lucide-react'
import { useEffect, useId, useRef, type ComponentProps, type ReactNode } from 'react'
import { Button } from '@/components/ui/Button'

/** What the browser does with a press by itself, so the panel works before our script is there, or without it. */
const opens = (panel: string) => ({ command: 'show-modal', commandfor: panel })
const closes = (panel: string) => ({ command: 'close', commandfor: panel })

interface Props {
  title: string
  /** What the button shows. */
  button: ReactNode
  kind?: ComponentProps<typeof Button>['kind']
  /** On a laptop it is a part of the page, and needs no button. */
  staysOnLaptop?: boolean
  children: ReactNode
}

/** A dialog that is not open can stand in the page like anything else. */
const IN_THE_PAGE =
  'lg:not-open:static lg:not-open:block lg:not-open:h-auto lg:not-open:w-full lg:not-open:max-w-none lg:not-open:overflow-visible lg:not-open:shadow-none'

/**
 * A button, and the panel that it opens at the side of the page. It is the browser's own dialog: the keyboard
 * stays inside, Escape closes it, and the button has the focus again afterwards.
 */
export function SidePanel({
  title,
  button,
  kind = 'ghost',
  staysOnLaptop = false,
  children,
}: Props) {
  const panel = useRef<HTMLDialogElement>(null)
  const id = useId()
  const titleId = `${id}title`

  useEffect(() => {
    const dialog = panel.current!
    // The header stays when a link leads to another page. And the dark area beside the panel is a part of it.
    const close = ({ target }: MouseEvent) => {
      if (target === dialog || (target as Element).closest('a')) dialog.close()
    }
    dialog.addEventListener('click', close)
    return () => dialog.removeEventListener('click', close)
  }, [])

  return (
    <>
      {/* Browsers from before 2026 do not know the command, so the script does the same. */}
      <div className={staysOnLaptop ? 'lg:hidden' : undefined}>
        <Button kind={kind} onClick={() => panel.current?.showModal()} {...opens(id)}>
          {button}
        </Button>
      </div>
      <dialog
        ref={panel}
        id={id}
        aria-labelledby={titleId}
        closedby="any"
        className={`group/panel m-0 h-dvh max-h-none w-4/5 max-w-xs overflow-y-auto overscroll-contain bg-background text-foreground shadow-xl transition-transform backdrop:bg-scrim starting:open:-translate-x-full ${staysOnLaptop ? IN_THE_PAGE : ''}`}
      >
        <div className="space-y-2 p-4 lg:group-not-open/panel:p-0">
          <div
            className={`flex min-h-11 items-center justify-between ${staysOnLaptop ? '' : 'pl-3'}`}
          >
            <h2 id={titleId} className="text-lg font-semibold">
              {title}
            </h2>
            <div className="lg:group-not-open/panel:hidden">
              <Button
                kind="ghost"
                size="icon"
                aria-label="Close"
                onClick={() => panel.current?.close()}
                {...closes(id)}
              >
                <X aria-hidden />
              </Button>
            </div>
          </div>
          {children}
        </div>
      </dialog>
    </>
  )
}
