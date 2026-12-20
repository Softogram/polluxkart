'use client'

import { Menu, X } from 'lucide-react'
import { useEffect, useId, useRef, type ReactNode } from 'react'
import { Button } from '@/components/ui/Button'

/** What the browser does with a press by itself, so the panel works before our script is there, or without it. */
const opens = (panel: string) => ({ command: 'show-modal', commandfor: panel })
const closes = (panel: string) => ({ command: 'close', commandfor: panel })

/**
 * A button, and the panel that it opens at the side of the page. It is the browser's own dialog: the keyboard
 * stays inside, Escape closes it, and the button has the focus again afterwards.
 */
export function SidePanel({ title, children }: { title: string; children: ReactNode }) {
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
      <Button kind="ghost" onClick={() => panel.current?.showModal()} {...opens(id)}>
        <Menu aria-hidden />
        <span className="sr-only sm:not-sr-only">{title}</span>
      </Button>
      <dialog
        ref={panel}
        id={id}
        aria-labelledby={titleId}
        closedby="any"
        className="m-0 h-dvh max-h-none w-4/5 max-w-xs overflow-y-auto overscroll-contain bg-background text-foreground shadow-xl transition-transform backdrop:bg-scrim starting:open:-translate-x-full"
      >
        <div className="space-y-2 p-4">
          <div className="flex items-center justify-between pl-3">
            <h2 id={titleId} className="text-lg font-semibold">
              {title}
            </h2>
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
          {children}
        </div>
      </dialog>
    </>
  )
}
