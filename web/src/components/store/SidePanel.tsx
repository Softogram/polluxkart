'use client'

import { X } from 'lucide-react'
import {
  useEffect,
  useId,
  useRef,
  type ComponentProps,
  type ReactNode,
  type RefObject,
} from 'react'
import { Button } from '@/components/ui/Button'

/** What the browser does with a press by itself, so the panel works before our script is there, or without it. */
const opens = (panel: string) => ({ command: 'show-modal', commandfor: panel })
const closes = (panel: string) => ({ command: 'close', commandfor: panel })

/**
 * How wide a panel is: a list of links; the menu, whose rows have a picture (340 pixels on a phone and 400 on a
 * laptop, #407); or room for more, such as the lines of the cart.
 */
const WIDTHS = {
  narrow: 'w-4/5 max-w-xs',
  menu: 'w-85 max-w-11/12 lg:w-100',
  wide: 'w-11/12 max-w-sm',
}

/** The ground of the panel: the page's, or sage, as the admin's menu (#424). */
const GROUNDS = {
  background: 'bg-background',
  secondary: 'bg-secondary',
}

/** Each panel comes in from the edge where its button stands. */
const SIDES = {
  left: 'm-0 starting:open:-translate-x-full',
  right: 'my-0 mr-0 ml-auto starting:open:translate-x-full',
}

interface Props {
  title: string
  /** What the button shows. */
  button: ReactNode
  /** The name of the button, when what it shows does not say everything, such as a number. */
  label?: string
  /** Over the button and outside it, such as a number that its name says already. */
  beside?: ReactNode
  kind?: ComponentProps<typeof Button>['kind']
  side?: keyof typeof SIDES
  width?: keyof typeof WIDTHS
  ground?: keyof typeof GROUNDS
  /** On a laptop it is a part of the page, and needs no button. */
  staysOnLaptop?: boolean
  /** With `staysOnLaptop`: on a laptop its title is only for screen readers, because the page around it says it. */
  titleOnPhoneOnly?: boolean
  /** On a laptop another button opens it, a `PanelButton` with the same `id`. */
  buttonOnPhoneOnly?: boolean
  /** Of the panel, for a `PanelButton` somewhere else on the page. */
  id?: string
  /** When the button opens it. */
  onOpen?: () => void
  /** For the content, to give the focus to the title with `focusOn` when the part that had it is gone. */
  titleRef?: RefObject<HTMLHeadingElement | null>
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
  label,
  beside,
  kind = 'ghost',
  side = 'left',
  width = 'narrow',
  ground = 'background',
  staysOnLaptop = false,
  titleOnPhoneOnly = false,
  buttonOnPhoneOnly = false,
  id: given,
  onOpen,
  titleRef,
  children,
}: Props) {
  const panel = useRef<HTMLDialogElement>(null)
  const made = useId()
  const id = given ?? made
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
      <div className={staysOnLaptop || buttonOnPhoneOnly ? 'relative lg:hidden' : 'relative'}>
        <Button
          kind={kind}
          aria-label={label}
          onClick={() => {
            panel.current?.showModal()
            onOpen?.()
          }}
          {...opens(id)}
        >
          {button}
        </Button>
        {beside}
      </div>
      <dialog
        ref={panel}
        id={id}
        aria-labelledby={titleId}
        closedby="any"
        className={`group/panel h-dvh max-h-none overflow-y-auto overscroll-contain ${GROUNDS[ground]} text-foreground shadow-xl transition-transform backdrop:bg-scrim ${SIDES[side]} ${WIDTHS[width]} ${staysOnLaptop ? IN_THE_PAGE : ''}`}
      >
        <div className="space-y-2 p-4 lg:group-not-open/panel:p-0">
          <div
            className={`flex min-h-11 items-center justify-between ${staysOnLaptop ? '' : 'pl-3'} ${titleOnPhoneOnly ? 'lg:group-not-open/panel:sr-only' : ''}`}
          >
            <h2 ref={titleRef} id={titleId} className="text-lg font-semibold outline-none">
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

interface ButtonProps {
  /** The `id` of the `SidePanel` that it opens. */
  panel: string
  kind?: ComponentProps<typeof Button>['kind']
  children: ReactNode
}

/**
 * A second button for a panel, somewhere else on the page, such as the menu's on a laptop. It too works without
 * JavaScript, and the focus comes back to it when the panel closes.
 */
export function PanelButton({ panel, kind = 'ghost', children }: ButtonProps) {
  return (
    <Button
      kind={kind}
      onClick={() => (document.getElementById(panel) as HTMLDialogElement | null)?.showModal()}
      {...opens(panel)}
    >
      {children}
    </Button>
  )
}
