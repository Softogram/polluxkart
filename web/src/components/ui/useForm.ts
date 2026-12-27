'use client'

import { useState, type SyntheticEvent } from 'react'
import type { FieldError } from '@/lib/api/errors'
import { mistakesIn, sortMistakes, type Mistakes } from '@/lib/api/explain'

type Control = HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement

/**
 * Checks a form, sends it, and says what is wrong with which field. The rules stand in the HTML of the
 * fields (required, type, minLength, pattern) and the browser checks them. The API checks everything
 * again, and its mistakes appear in the same places with the same words.
 *
 * The names of the fields are those of the API. `send` throws what `unwrap` throws.
 */
export function useForm<Name extends string>(
  names: readonly Name[],
  send: (values: Record<Name, string>) => Promise<void>,
) {
  const [mistakes, setMistakes] = useState<Mistakes<Name>>({ fields: {}, form: null })
  const [pending, setPending] = useState(false)

  async function submit(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    let found = sortMistakes(brokenRulesIn(form), names)
    if (Object.keys(found.fields).length === 0) {
      setPending(true)
      try {
        await send(Object.fromEntries(new FormData(form)) as Record<Name, string>)
      } catch (error) {
        found = mistakesIn(error, names)
      } finally {
        setPending(false)
      }
    }
    setMistakes(found)
    const first = names.find((name) => found.fields[name])
    if (first) focusOn(form.elements.namedItem(first))
  }

  return {
    mistakes,
    pending,
    /** For the form itself. */
    form: {
      // Somebody can press the button before our script runs, and then the browser sends the form by
      // itself. Without this, it would write the password into the address, and so into every log.
      method: 'post',
      // The browser would show words of its own.
      noValidate: true,
      onSubmit: (event: SyntheticEvent<HTMLFormElement>) => void submit(event),
    },
  }
}

/** Radio buttons share their name, and the first of them takes the focus, as Tab would give it to them. */
function focusOn(control: Element | RadioNodeList | null) {
  const one = control instanceof RadioNodeList ? control[0] : control
  ;(one as Control | undefined)?.focus()
}

function brokenRulesIn(form: HTMLFormElement): FieldError[] {
  return [...form.elements].flatMap((element) => {
    const { name, validity } = element as Control
    return name && !validity.valid ? [{ field: name, code: codeOf(validity) }] : []
  })
}

function codeOf(broken: ValidityState): FieldError['code'] {
  if (broken.valueMissing) return 'required'
  if (broken.tooShort || broken.tooLong) return 'invalid_length'
  if (broken.typeMismatch || broken.patternMismatch) return 'invalid_format'
  if (broken.rangeUnderflow || broken.rangeOverflow) return 'out_of_range'
  return 'invalid'
}
