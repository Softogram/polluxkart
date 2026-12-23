'use client'

import { CircleAlert, PackageCheck, SearchCheck, type LucideIcon } from 'lucide-react'
import Link from 'next/link'
import { useEffect, useState, type ReactNode } from 'react'
import { Message } from '@/components/states/Message'
import { Button, buttonStyle } from '@/components/ui/Button'
import { ApiError, type ErrorCode } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { openAnew } from '@/lib/open-anew'
import { confirmationOf, orderPageOf } from '@/lib/orders'
import { verifyPayment, type RazorpayPaid } from '@/lib/payments'

/** How long the page waits before it asks again by itself, in seconds. */
const WAITS = [2, 4, 8]

/** The failures that a moment later may be over: the API or Razorpay gave no answer that says anything. */
const PASSING: readonly ErrorCode[] = [
  'payment_check_unavailable',
  'service_unavailable',
  'unreachable',
  'unreadable_answer',
]

type State =
  | { kind: 'checking' }
  | { kind: 'paid' }
  | { kind: 'still checking' }
  | { kind: 'being checked'; error: ApiError }
  | { kind: 'not verified'; error: ApiError }
  | { kind: 'failed'; error: unknown }

interface CheckPaymentProps {
  number: string
  /** What Razorpay's window gave the page. */
  report: RazorpayPaid
}

/**
 * Asks the API whether the payment that the window reported is real, until it knows (#139). Only its answer opens the
 * confirmation page. Whatever it answers, nothing here offers to pay again: the shopper's money may be on its way.
 */
export function CheckPayment({ number, report }: CheckPaymentProps) {
  const [state, setState] = useState<State>({ kind: 'checking' })
  // "Check again" begins another round with the same report.
  const [round, setRound] = useState(1)

  useEffect(() => {
    let left = false
    let clock: ReturnType<typeof setTimeout> | undefined

    async function ask(waits: readonly number[]) {
      const next = await answerTo(number, report)
      if (left) return
      if (next.kind === 'still checking' && waits.length > 0) {
        const [seconds, ...others] = waits
        clock = setTimeout(() => void ask(others), seconds! * 1000)
        return
      }
      setState(next)
      // In place of this page, so the back button does not lead to a paid order's window.
      if (next.kind === 'paid') void openAnew(confirmationOf(number))
    }

    void ask(WAITS)
    return () => {
      left = true
      clearTimeout(clock)
    }
  }, [number, report, round])

  const again = (
    <Button
      onClick={() => {
        setState({ kind: 'checking' })
        setRound(round + 1)
      }}
    >
      Check again
    </Button>
  )

  switch (state.kind) {
    case 'checking':
      return (
        <div role="status" aria-busy="true">
          <Said key="checking" icon={SearchCheck} title="Checking your payment">
            <p className="text-muted-foreground">
              This takes a moment. Please keep this page open, and do not pay again.
            </p>
          </Said>
        </div>
      )
    case 'paid':
      return (
        <div role="status">
          <Said key="paid" icon={PackageCheck} title="Thank you, your payment is through">
            <p className="text-muted-foreground">We are opening your order.</p>
          </Said>
        </div>
      )
    case 'still checking':
      return (
        <Said
          key="still checking"
          icon={SearchCheck}
          title="Your payment is still being checked"
          number={number}
          action={again}
        >
          <p className="text-muted-foreground">
            Please do not pay again. We send you an email once your payment is confirmed.
          </p>
        </Said>
      )
    case 'being checked':
      return (
        <Said
          key="being checked"
          icon={SearchCheck}
          title="We are checking your payment"
          number={number}
        >
          <p className="text-muted-foreground">{explain(state.error)}</p>
        </Said>
      )
    case 'not verified':
      return (
        <Said
          key="not verified"
          icon={CircleAlert}
          title="We could not confirm this payment"
          number={number}
        >
          <p className="text-muted-foreground">{explain(state.error)}</p>
        </Said>
      )
    case 'failed':
      return (
        <div role="alert">
          <Said
            key="failed"
            icon={CircleAlert}
            title="We could not check your payment"
            number={number}
            action={again}
          >
            <p className="text-muted-foreground">{explain(state.error)}</p>
            {state.error instanceof ApiError && state.error.requestId && (
              <p className="text-xs text-muted-foreground">
                Reference:{' '}
                <span className="font-mono break-all select-all">{state.error.requestId}</span>
              </p>
            )}
          </Said>
        </div>
      )
  }
}

/** What the API says of the report, as one of the states of this page. */
async function answerTo(number: string, report: RazorpayPaid): Promise<State> {
  try {
    const { state } = await verifyPayment(number, report)
    return state === 'PAID' ? { kind: 'paid' } : { kind: 'still checking' }
  } catch (error) {
    if (!(error instanceof ApiError)) return { kind: 'failed', error }
    if (PASSING.includes(error.code)) return { kind: 'still checking' }
    if (error.code === 'payment_being_checked') return { kind: 'being checked', error }
    if (error.code === 'payment_not_verified') return { kind: 'not verified', error }
    return { kind: 'failed', error }
  }
}

interface SaidProps {
  icon: LucideIcon
  title: string
  /** The order that the shopper can go to from here, once there is nothing to wait for. */
  number?: string
  action?: ReactNode
  children: ReactNode
}

/** One state of the page. Its heading takes the focus, so it is read out in place of the one before. */
function Said({ icon, title, number, action, children }: SaidProps) {
  return (
    <Message icon={icon} title={title} isPage takesFocus>
      {children}
      {number && (
        <div className="flex flex-wrap justify-center gap-3">
          {action}
          <Link href={orderPageOf(number)} className={buttonStyle({ kind: 'outline' })}>
            See your order
          </Link>
        </div>
      )}
    </Message>
  )
}
