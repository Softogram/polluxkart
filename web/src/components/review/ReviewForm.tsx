'use client'

import { useId } from 'react'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Radio, Textarea } from '@/components/ui/Field'
import { useForm } from '@/components/ui/useForm'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { components } from '@/lib/api/schema'
import { starsInWords, WHAT_IS_PUBLISHED } from '@/lib/review-words'
import { Stars } from './Stars'

type Own = components['schemas']['MyReviewOwn']

/** The names of the API's form. */
const NAMES = ['rating', 'title', 'text', 'shownAs'] as const

/** As long as the API takes them (MyReviewController.Form). */
export const MOST = { title: 100, text: 2000, shownAs: 40 } as const

interface Props {
  product: string
  /** The review to change, or null for a new one. */
  review: Own | null
  /** The first word of the shopper's name, for a new review. */
  shownAs: string
  onSaved: (review: Own) => void
  onCancel: () => void
}

/**
 * Writes the shopper's review, or changes it. The API checks everything again, and says which product only a shopper
 * who received it may review. Nothing of it stays in the browser.
 */
export function ReviewForm({ product, review, shownAs, onSaved, onCancel }: Props) {
  const errorId = useId()
  const { form, mistakes, pending } = useForm(NAMES, async (values) => {
    const path = { params: { path: { product } } }
    const body = { ...values, rating: Number(values.rating) }
    onSaved(
      await unwrap(
        review
          ? browserApi.PUT('/api/v1/reviews/mine/{product}', { ...path, body })
          : browserApi.POST('/api/v1/reviews/mine/{product}', { ...path, body }),
      ),
    )
  })
  const wrong = mistakes.fields

  return (
    <form {...form} className="max-w-xl space-y-4">
      {/* The rules of the shop, before anything is written (#161). */}
      <p className="text-sm text-muted-foreground">{WHAT_IS_PUBLISHED}</p>
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <fieldset aria-describedby={wrong.rating ? errorId : undefined} className="space-y-1">
        <legend className="text-sm font-medium">Your rating</legend>
        <div className="flex flex-wrap gap-x-4">
          {[1, 2, 3, 4, 5].map((stars) => (
            <Radio
              key={stars}
              name="rating"
              value={stars}
              required
              defaultChecked={review?.rating === stars}
              label={<Stars filled={stars}>{starsInWords(stars)}</Stars>}
            />
          ))}
        </div>
        {wrong.rating && (
          <p id={errorId} className="text-sm text-destructive">
            {wrong.rating}
          </p>
        )}
      </fieldset>
      <Field label="Title" error={wrong.title}>
        {(field) => (
          <Input
            {...field}
            name="title"
            required
            maxLength={MOST.title}
            defaultValue={review?.title}
          />
        )}
      </Field>
      <Field label="Your review" hint="What you liked, and what you did not." error={wrong.text}>
        {(field) => (
          <Textarea
            {...field}
            name="text"
            required
            rows={6}
            maxLength={MOST.text}
            defaultValue={review?.text}
          />
        )}
      </Field>
      <Field
        label="Shown as"
        hint="The name that others read beside your review."
        error={wrong.shownAs}
      >
        {(field) => (
          <Input
            {...field}
            name="shownAs"
            required
            maxLength={MOST.shownAs}
            autoComplete="given-name"
            defaultValue={review?.shownAs ?? shownAs}
          />
        )}
      </Field>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" pending={pending}>
          {review ? 'Save the change' : 'Send the review'}
        </Button>
        <Button kind="outline" onClick={onCancel}>
          Go back
        </Button>
      </div>
    </form>
  )
}
