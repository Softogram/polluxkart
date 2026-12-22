import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'
import { NewTitle } from '@/components/ui/NewTitle'

interface MessageProps {
  icon: LucideIcon
  title: string
  /** There is nothing else on the page, so the title is the heading of the page. */
  isPage?: boolean
  /** It takes the place of a form after sending, so the title takes the focus and is read out. */
  takesFocus?: boolean
  children: ReactNode
}

/** The shape that the states share: a round sign, a heading, and what to do. */
export function Message(props: MessageProps) {
  const Heading = props.isPage ? 'h1' : 'h2'
  return (
    <div className="flex flex-col items-center gap-4 px-4 py-16 text-center">
      <div className="flex size-20 items-center justify-center rounded-full bg-muted">
        <props.icon aria-hidden className="size-10 text-muted-foreground" />
      </div>
      {props.takesFocus ? (
        <NewTitle level={props.isPage ? 1 : 2}>{props.title}</NewTitle>
      ) : (
        <Heading className="text-2xl font-bold">{props.title}</Heading>
      )}
      {props.children}
    </div>
  )
}
