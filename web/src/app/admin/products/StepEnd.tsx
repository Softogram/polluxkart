'use client'

import { ArrowRight } from 'lucide-react'
import type { Route } from 'next'
import { useRef } from 'react'
import { Button } from '@/components/ui/Button'
import { DRAFTS, stepAddress, STEPS, type Step } from './steps'

type Choice = 'next' | 'stop'

/**
 * Where a form of a product goes after its "Save": for a draft the next step, or the drafts after "Save and stop
 * here"; for a product that was on sale, its page.
 */
export function useAfterSave(step: Step | undefined) {
  // Which of the two buttons sent the form. Enter in a field presses the first one, as the browser does.
  const choice = useRef<Choice>('next')
  return {
    choose: (one: Choice) => () => {
      choice.current = one
    },
    addressFor: (id: string): Route => {
      if (step === undefined) return `/admin/products/${id}` as Route
      return choice.current === 'stop' ? DRAFTS : stepAddress(id, (step + 1) as Step)
    },
  }
}

interface Props {
  step: Step
  pending: boolean
  choose: (one: Choice) => () => void
}

/** The end of a step of a draft: on to the next step, or stop here and go on another day. */
export function StepEnd({ step, pending, choose }: Props) {
  return (
    <div className="flex flex-col gap-3 border-t border-border pt-5 lg:flex-row lg:items-center">
      <Button type="submit" size="phoneWide" pending={pending} onClick={choose('next')}>
        {STEPS[step].onward}
        <ArrowRight aria-hidden />
      </Button>
      <Button
        type="submit"
        kind="outline"
        size="phoneWide"
        pending={pending}
        onClick={choose('stop')}
      >
        Save and stop here
      </Button>
      <p className="text-sm text-muted-foreground">It stays a draft. Only admins see it.</p>
    </div>
  )
}
