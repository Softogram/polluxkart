import { CircleAlert } from 'lucide-react'
import type { ReactNode } from 'react'
import { Message } from './Message'
import { RetryButton } from './RetryButton'

interface FailedProps {
  /** The request id. Support finds the log lines with it. */
  reference: string | null
  /** Without it, the server builds the page again. */
  onRetry?: () => unknown
  isPage?: boolean
  /** The sentence that says what happened. */
  children: ReactNode
}

/** Something went wrong. Never show made-up content instead. */
export function Failed({ reference, onRetry, isPage, children }: FailedProps) {
  return (
    <div role="alert">
      <Message icon={CircleAlert} title="That did not work" isPage={isPage}>
        <p className="text-muted-foreground">{children}</p>
        <RetryButton onRetry={onRetry} />
        {reference && (
          <p className="text-xs text-muted-foreground">
            Reference: <span className="font-mono break-all select-all">{reference}</span>
          </p>
        )}
      </Message>
    </div>
  )
}
