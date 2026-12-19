import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'

/** The shape that the states share: a round sign, a heading, and what to do. */
export function Message(props: { icon: LucideIcon; title: string; children: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-4 px-4 py-16 text-center">
      <div className="flex size-20 items-center justify-center rounded-full bg-muted">
        <props.icon aria-hidden className="size-10 text-muted-foreground" />
      </div>
      <h2 className="text-2xl font-bold">{props.title}</h2>
      {props.children}
    </div>
  )
}
