'use client'

import { CircleAlert, CreditCard, SearchCheck, TimerOff } from 'lucide-react'
import Link from 'next/link'
import { useEffect, useRef, useState } from 'react'
import { Message } from '@/components/states/Message'
import { Button, buttonStyle } from '@/components/ui/Button'
import { ApiError, type ErrorCode } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { formatPaise } from '@/lib/format'
import { orderPageOf } from '@/lib/orders'
import {
  loadRazorpay,
  readableUntil,
  startPayment,
  windowOptions,
  WindowNotLoaded,
  type RazorpayPaid,
  type RazorpayWindow,
  type StartedPayment,
} from '@/lib/payments'
import { CheckPayment } from './CheckPayment'

/** The answers that say this order cannot be paid here: trying again would get the same. */
const REFUSALS: readonly ErrorCode[] = [
  'order_not_awaiting_payment',
  'payment_too_late',
  'payment_attempts_used_up',
]

type State =
  | { kind: 'starting' }
  | { kind: 'open'; payment: StartedPayment }
  | { kind: 'closed'; payment: StartedPayment }
  | { kind: 'paid'; report: RazorpayPaid }
  | { kind: 'over' }
  | { kind: 'refused'; error: ApiError }
  | { kind: 'being checked'; error: ApiError }
  | { kind: 'unavailable'; error: ApiError }
  | { kind: 'failed'; error: unknown }
  | { kind: 'not loaded' }

interface PayProps {
  number: string
  /** The address of Razorpay's script, which the page's security policy allows. */
  script: string
}

/**
 * Starts the payment of the order once for each visit, and opens Razorpay's window for it by itself. Every amount is
 * the API's. Closing the window keeps the same Razorpay order, so "Pay" opens it again without a request; only a
 * failure of Razorpay needs a new attempt, with a new key. Once the window reports a payment, the page only checks it
 * (#139), and nothing here offers to pay again.
 */
export function Pay({ number, script }: PayProps) {
  // One key for each visit, and a new one only after Razorpay did not create its order.
  const key = useRef<string | null>(null)
  const busy = useRef(false)
  const shown = useRef<RazorpayWindow | null>(null)
  const timeIsOver = useRef(false)
  const clock = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  const [state, setState] = useState<State>({ kind: 'starting' })

  async function begin(withANewKey: boolean) {
    if (busy.current) return
    busy.current = true
    if (withANewKey || key.current === null) key.current = crypto.randomUUID()
    setState({ kind: 'starting' })
    try {
      const [payment, Razorpay] = await Promise.all([
        startPayment(number, key.current),
        loadRazorpay(script),
      ])
      const paying = new Razorpay(
        windowOptions(number, payment, {
          paid: (report) => setState({ kind: 'paid', report }),
          closed: () =>
            unlessPaid(timeIsOver.current ? { kind: 'over' } : { kind: 'closed', payment }),
        }),
      )
      shown.current = paying
      paying.open()
      setState({ kind: 'open', payment })
      endsAfter(payment.secondsLeft)
    } catch (error) {
      if (error instanceof WindowNotLoaded) setState({ kind: 'not loaded' })
      else if (error instanceof ApiError && REFUSALS.includes(error.code))
        setState({ kind: 'refused', error })
      else if (error instanceof ApiError && error.code === 'payment_being_checked')
        setState({ kind: 'being checked', error })
      else if (error instanceof ApiError && error.code === 'payment_unavailable')
        setState({ kind: 'unavailable', error })
      else setState({ kind: 'failed', error })
    } finally {
      busy.current = false
    }
  }

  /** A payment that was made is checked, also when the window closes after it or the time runs out. */
  function unlessPaid(next: State) {
    setState((now) => (now.kind === 'paid' ? now : next))
  }

  /** Razorpay's window closes itself then, and this page offers no "Pay" any more. */
  function endsAfter(seconds: number) {
    clearTimeout(clock.current)
    clock.current = setTimeout(
      () => {
        timeIsOver.current = true
        shown.current?.close()
        unlessPaid({ kind: 'over' })
      },
      Math.max(0, seconds) * 1000,
    )
  }

  function reopen(payment: StartedPayment) {
    shown.current?.open()
    setState({ kind: 'open', payment })
  }

  useEffect(() => {
    void begin(false)
    return () => clearTimeout(clock.current)
    // Once, when the page has started.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const order = (
    <Link href={orderPageOf(number)} className={buttonStyle({ kind: 'outline' })}>
      See your order
    </Link>
  )

  switch (state.kind) {
    case 'starting':
      return (
        <div role="status" aria-busy="true">
          <Message icon={CreditCard} title="Pay for your order" isPage>
            <p className="text-muted-foreground">The payment window opens in a moment.</p>
          </Message>
        </div>
      )
    case 'open':
      return (
        <Message icon={CreditCard} title="Pay for your order" isPage>
          <p className="text-muted-foreground">
            Pay {formatPaise(state.payment.amountPaise)} for order {number} in the payment window.
          </p>
        </Message>
      )
    case 'closed':
      return (
        <Message icon={CreditCard} title="You closed the payment window" isPage takesFocus>
          <p className="text-muted-foreground">
            Your order waits for its payment until {readableUntil(state.payment.payBefore)}.
          </p>
          <div className="flex flex-wrap justify-center gap-3">
            <Button onClick={() => reopen(state.payment)}>
              Pay {formatPaise(state.payment.amountPaise)}
            </Button>
            {order}
          </div>
        </Message>
      )
    case 'paid':
      return <CheckPayment number={number} report={state.report} />
    case 'over':
      return (
        <Message icon={TimerOff} title="The time to pay is over" isPage takesFocus>
          <p className="text-muted-foreground">
            This order was not paid in time, and nothing was charged.
          </p>
          {order}
        </Message>
      )
    case 'refused':
      return (
        <Message icon={CircleAlert} title="This order cannot be paid here" isPage takesFocus>
          <p className="text-muted-foreground">{explain(state.error)}</p>
          {order}
        </Message>
      )
    case 'being checked':
      return (
        <Message icon={SearchCheck} title="We are checking your payment" isPage takesFocus>
          <p className="text-muted-foreground">{explain(state.error)}</p>
          {order}
        </Message>
      )
    case 'not loaded':
      return (
        <Failure onRetry={() => begin(false)} reference={null}>
          We could not load the payment window. Please check your connection and try again.
        </Failure>
      )
    case 'unavailable':
      // That attempt is closed, so trying again starts the next one.
      return (
        <Failure onRetry={() => begin(true)} reference={state.error.requestId}>
          {explain(state.error)}
        </Failure>
      )
    case 'failed':
      // The attempt may exist, so trying again asks with the same key.
      return (
        <Failure
          onRetry={() => begin(false)}
          reference={state.error instanceof ApiError ? state.error.requestId : null}
        >
          {explain(state.error)}
        </Failure>
      )
  }
}

interface FailureProps {
  onRetry: () => unknown
  reference: string | null
  children: string
}

/** Like the shared failure, with its heading taking the focus in place of the window. */
function Failure({ onRetry, reference, children }: FailureProps) {
  return (
    <div role="alert">
      <Message icon={CircleAlert} title="That did not work" isPage takesFocus>
        <p className="text-muted-foreground">{children}</p>
        <Button onClick={() => void onRetry()}>Try again</Button>
        {reference && (
          <p className="text-xs text-muted-foreground">
            Reference: <span className="font-mono break-all select-all">{reference}</span>
          </p>
        )}
      </Message>
    </div>
  )
}
