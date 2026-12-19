'use client'

import { useEffect, useId, useRef, type ReactNode } from 'react'
import { Button } from './Button'

interface Props {
  open: boolean
  /** Names what it is about, such as "Cancel order PK-1024?". */
  title: string
  /** What will happen, with the amount if money moves. */
  children: ReactNode
  /** The words on the button that does it, such as "Cancel the order". */
  confirm: string
  pending?: boolean
  onConfirm: () => void
  onClose: () => void
}

/** Asks before something that cannot be undone, or that moves money. */
export function ConfirmDialog(props: Props) {
  const { open, title, children, confirm, pending = false, onConfirm, onClose } = props
  const dialog = useRef<HTMLDialogElement>(null)
  const id = useId()
  const [titleId, textId] = [`${id}title`, `${id}text`]

  useEffect(() => {
    // The browser then keeps the focus inside, and puts everything else out of reach.
    if (open) dialog.current?.showModal()
    else dialog.current?.close()
  }, [open])

  return (
    <dialog
      ref={dialog}
      role="alertdialog"
      aria-labelledby={titleId}
      aria-describedby={textId}
      // The Escape key. The page decides, so that "open" is always true to what is shown.
      onCancel={(event) => {
        event.preventDefault()
        if (!pending) onClose()
      }}
      className="m-auto w-full max-w-lg space-y-4 rounded-lg border bg-background p-6 text-foreground shadow-lg backdrop:bg-scrim"
    >
      <h2 id={titleId} className="text-lg font-semibold">
        {title}
      </h2>
      <div id={textId} className="text-sm text-muted-foreground">
        {children}
      </div>
      <div className="flex flex-wrap justify-end gap-2">
        <Button kind="outline" disabled={pending} onClick={onClose}>
          Go back
        </Button>
        <Button kind="destructive" pending={pending} onClick={onConfirm}>
          {confirm}
        </Button>
      </div>
    </dialog>
  )
}
