'use client'

import { Landmark, List, LocateFixed, Map as MapIcon, type LucideIcon } from 'lucide-react'
import { useRouter } from 'next/navigation'
import { useId, useRef, useState, useTransition, type ReactNode, type SyntheticEvent } from 'react'
import { flushSync } from 'react-dom'
import { Button } from '@/components/ui/Button'
import { Checkbox, Field, FormAlert, Input, Radio, Select, Textarea } from '@/components/ui/Field'
import { STATES } from '@/lib/address'
import { browserApi } from '@/lib/api/browser'
import { unwrap } from '@/lib/api/errors'
import type { Mistakes } from '@/lib/api/explain'
import type { State } from '@/lib/delivery'
import {
  COVER_PARTS,
  draftOf,
  formOf,
  hasPart,
  partCountOf,
  partOfField,
  readsOf,
  type CoverPart,
  MOST_CIRCLES,
  MOST_PINCODES,
  mistakesOfArea,
  pincodesOf,
  previewOf,
  type AreaForm as Form,
  type Detail,
  type Draft,
  type DraftField,
  type Place,
  type StatePlaces,
} from '@/lib/delivery-areas'
import { Columns, Deciding, Question, Reads, Slip } from '../Look'
import { PromiseFields } from './PromiseFields'

const LIST = '/admin/delivery-areas'
const NO_MISTAKES: Mistakes<DraftField> = { fields: {}, form: null }

const byName = (one: State, other: State) => STATES[one].localeCompare(STATES[other], 'en-IN')
const pincodes = (count: number) =>
  `${count.toLocaleString('en-IN')} ${count === 1 ? 'pincode' : 'pincodes'}`

interface Props {
  /** Without one, it adds a new area. */
  area?: Detail
  /** Every state with its districts, as the directory has them. */
  places: StatePlaces[]
  /** Below the rest of the column at the right, such as "If it must go". */
  more?: ReactNode
}

const TILES: Record<CoverPart, { name: string; icon: LucideIcon }> = {
  states: { name: 'Whole states', icon: MapIcon },
  districts: { name: 'Districts', icon: Landmark },
  pincodes: { name: 'Pincodes', icon: List },
  circles: { name: 'A circle', icon: LocateFixed },
}

/** The look of a tile, open or not. */
const TILE_LOOKS = {
  open: 'border-primary-dark bg-secondary text-secondary-foreground',
  closed: 'border-border bg-card text-card-foreground',
}

/**
 * What an area covers and what its shoppers read. Nothing is saved before the admin has seen how many
 * pincodes move, and any change after that asks again, so that the numbers on the screen are those of
 * what is saved.
 */
export function AreaForm({ area, places, more }: Props) {
  const router = useRouter()
  const top = useRef<HTMLFormElement>(null)
  const [draft, setDraft] = useState<Draft>(() => draftOf(area))
  const [place, setPlace] = useState<Place>('FIRST')
  const [mistakes, setMistakes] = useState(NO_MISTAKES)
  const [preview, setPreview] = useState<{ form: Form; sentences: string[] } | null>(null)
  const [pending, setPending] = useState(false)
  const [leaving, startLeaving] = useTransition()
  const [open, setOpen] = useState<CoverPart[]>(() =>
    COVER_PARTS.filter((part) => hasPart(draftOf(area), part)),
  )
  const covers = useId()

  const edit = (changes: Partial<Draft>) => {
    setDraft((before) => ({ ...before, ...changes }))
    setPreview(null)
  }

  const showMistakes = (found: Mistakes<DraftField>) => {
    // A part with a mistake opens first, so that its field can take the focus.
    const wrong = Object.keys(found.fields).flatMap((field) => partOfField(field) ?? [])
    flushSync(() => {
      setMistakes(found)
      setOpen((before) => [...new Set([...before, ...wrong])])
    })
    // The fields stand in the order of the form, and the alert above it is read out by itself.
    const first = [...top.current!.elements].find((control) =>
      control instanceof HTMLInputElement || control instanceof HTMLTextAreaElement
        ? control.name in found.fields
        : false,
    )
    ;(first as HTMLElement | undefined)?.focus()
  }

  async function ask(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    const checked = formOf(draft)
    if ('mistakes' in checked) return showMistakes(checked.mistakes)
    const form = area ? checked.form : { ...checked.form, place }
    setMistakes(NO_MISTAKES)
    setPending(true)
    try {
      const answer = await unwrap(
        area
          ? browserApi.POST('/api/v1/admin/inventory/delivery-areas/{id}/preview', {
              params: { path: { id: area.id }, query: { version: area.version } },
              body: { form },
            })
          : browserApi.POST('/api/v1/admin/inventory/delivery-areas/preview', { body: form }),
      )
      setPreview({ form, sentences: previewOf(answer, form.name) })
    } catch (error) {
      showMistakes(mistakesOfArea(error, draft))
    } finally {
      setPending(false)
    }
  }

  async function save() {
    const { form } = preview!
    setPending(true)
    try {
      await unwrap(
        area
          ? browserApi.PUT('/api/v1/admin/inventory/delivery-areas/{id}', {
              params: { path: { id: area.id }, query: { version: area.version } },
              body: form,
            })
          : browserApi.POST('/api/v1/admin/inventory/delivery-areas', { body: form }),
      )
      startLeaving(() => router.push(LIST))
    } catch (error) {
      setPreview(null)
      showMistakes(mistakesOfArea(error, draft))
    } finally {
      setPending(false)
    }
  }

  const toggle = (part: CoverPart) =>
    setOpen((before) =>
      before.includes(part) ? before.filter((one) => one !== part) : [...before, part],
    )
  const reads = readsOf(draft, area?.answered[0])

  return (
    <form
      ref={top}
      aria-label={area ? `Change ${area.name}` : 'Add a delivery area'}
      method="post"
      noValidate
      onSubmit={(event) => void ask(event)}
      className="space-y-5"
    >
      {mistakes.form && <FormAlert>{mistakes.form}</FormAlert>}
      <Columns
        side={
          <>
            <Deciding title="What changes">
              <div role="status" className="space-y-2 text-sm break-words">
                {preview?.sentences.map((sentence) => (
                  <p key={sentence}>{sentence}</p>
                ))}
              </div>
              {!preview && (
                <p className="text-sm">
                  See how many pincodes move to it, and from where, before anything is saved.
                </p>
              )}
              <Button
                type="submit"
                kind={preview ? 'outline' : 'primary'}
                size="wide"
                pending={pending && !preview}
              >
                Show what changes
              </Button>
              {preview && (
                <>
                  <Button
                    type="button"
                    size="wide"
                    pending={pending || leaving}
                    onClick={() => void save()}
                  >
                    {area ? 'Save' : 'Add the area'}
                  </Button>
                  <p className="text-sm">Shoppers read it at once.</p>
                </>
              )}
            </Deciding>
            <Reads title="What shoppers will read">
              <Slip>
                <p>{reads ?? 'Type the fewest and the most days, and the sentence stands here.'}</p>
              </Slip>
            </Reads>
            {more}
          </>
        }
      >
        <Question number={1} title="What do you call it?">
          <Field
            label="Name"
            hint="Shoppers never read it. Such as Lucknow city, or Courier list of March."
            error={mistakes.fields.name}
          >
            {(field) => (
              <Input
                {...field}
                name="name"
                value={draft.name}
                onChange={(event) => edit({ name: event.target.value })}
              />
            )}
          </Field>
        </Question>

        <Question
          number={2}
          title="What does it cover?"
          line="Press one of the four, or use more than one together."
          id={covers}
        >
          <ul aria-labelledby={covers} className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            {COVER_PARTS.map((part) => {
              const { name, icon: Icon } = TILES[part]
              const isOpen = open.includes(part)
              return (
                <li key={part}>
                  <button
                    type="button"
                    aria-expanded={isOpen}
                    aria-controls={`${covers}${part}`}
                    onClick={() => toggle(part)}
                    className={`flex min-h-11 w-full flex-col items-start gap-2 rounded-lg border-2 p-4 text-left text-sm ${TILE_LOOKS[isOpen ? 'open' : 'closed']}`}
                  >
                    <Icon aria-hidden className="size-5" />
                    <span className="font-semibold">{name}</span>{' '}
                    <span>{partCountOf(draft, part)}</span>
                  </button>
                </li>
              )
            })}
          </ul>
          {COVER_PARTS.map(
            (part) =>
              open.includes(part) && (
                <div key={part} id={`${covers}${part}`} className="space-y-3">
                  {part === 'states' && (
                    <States places={places} chosen={draft.states} edit={edit} />
                  )}
                  {part === 'districts' && (
                    <Districts places={places} chosen={draft.districts} edit={edit} />
                  )}
                  {part === 'pincodes' && (
                    <Pincodes draft={draft} edit={edit} mistake={mistakes.fields.pincodes} />
                  )}
                  {part === 'circles' && (
                    <Circles draft={draft} edit={edit} mistakes={mistakes.fields} />
                  )}
                </div>
              ),
          )}
        </Question>

        <Question number={3} title="Do we deliver there?">
          <PromiseFields
            question="Do we deliver there?"
            promise={draft}
            change={edit}
            mistakes={mistakes.fields}
          />
        </Question>

        {!area && (
          <Question number={4} title="Where in the list?">
            <fieldset className="space-y-1">
              <legend className="sr-only">Where in the list?</legend>
              <Radio
                name="place"
                checked={place === 'FIRST'}
                onChange={() => {
                  setPlace('FIRST')
                  setPreview(null)
                }}
                label="First, so that it answers before every other area"
              />
              <Radio
                name="place"
                checked={place === 'LAST'}
                onChange={() => {
                  setPlace('LAST')
                  setPreview(null)
                }}
                label="Last, just above Everywhere else"
              />
            </fieldset>
          </Question>
        )}
      </Columns>
    </form>
  )
}

type Edit = (changes: Partial<Draft>) => void

/** All 36, by name, each with how many pincodes the directory has there. */
function States({ places, chosen, edit }: { places: StatePlaces[]; chosen: State[]; edit: Edit }) {
  const count = new Map(places.map((place) => [place.state, place.pincodes]))
  const all = (Object.keys(STATES) as State[]).toSorted(byName)
  return (
    <fieldset className="grid gap-x-4 sm:grid-cols-2">
      <legend className="mb-2 text-sm font-medium">Whole states</legend>
      {all.map((state) => (
        <Checkbox
          key={state}
          name="states"
          value={state}
          checked={chosen.includes(state)}
          onChange={(event) =>
            edit({
              states: event.target.checked
                ? [...chosen, state].toSorted(byName)
                : chosen.filter((one) => one !== state),
            })
          }
          label={`${STATES[state]} (${pincodes(count.get(state) ?? 0)})`}
        />
      ))}
    </fieldset>
  )
}

type District = Draft['districts'][number]

/**
 * A district is chosen by its state first, because two states may have districts of one name. Then its
 * districts stand as boxes to tick, and the districts of all states stand in a list, each with "Remove".
 */
function Districts({
  places,
  chosen,
  edit,
}: {
  places: StatePlaces[]
  chosen: District[]
  edit: Edit
}) {
  const withDistricts = places
    .filter((place) => place.districts.length > 0)
    .toSorted((one, other) => byName(one.state, other.state))
  const [state, setState] = useState<State | ''>('')
  const districts = places.find((place) => place.state === state)?.districts ?? []
  const isChosen = (one: District) =>
    chosen.some((other) => other.state === one.state && other.name === one.name)
  const without = (one: District) =>
    chosen.filter((other) => other.state !== one.state || other.name !== one.name)

  return (
    <fieldset className="space-y-3">
      <legend className="mb-2 text-sm font-medium">Districts</legend>
      {chosen.length > 0 && (
        <ul aria-label="Chosen districts" className="space-y-1">
          {chosen.map((one) => (
            <li
              key={`${one.state} ${one.name}`}
              className="flex flex-wrap items-center justify-between gap-2 text-sm"
            >
              <span className="break-words">
                {one.name}, {STATES[one.state]}
              </span>
              <Button type="button" kind="ghost" onClick={() => edit({ districts: without(one) })}>
                Remove{' '}
                <span className="sr-only">
                  {one.name}, {STATES[one.state]}
                </span>
              </Button>
            </li>
          ))}
        </ul>
      )}
      {withDistricts.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          The shop knows no districts until the directory of pincodes is brought in.
        </p>
      ) : (
        <>
          <Field label="State of the district">
            {(field) => (
              <Select
                {...field}
                value={state}
                onChange={(event) => setState(event.target.value as State | '')}
              >
                <option value="">Choose a state</option>
                {withDistricts.map((place) => (
                  <option key={place.state} value={place.state}>
                    {STATES[place.state]}
                  </option>
                ))}
              </Select>
            )}
          </Field>
          {state && (
            <fieldset className="grid gap-x-4 sm:grid-cols-2">
              <legend className="sr-only">Districts of {STATES[state]}</legend>
              {districts.map(({ name, pincodes: count }) => (
                <Checkbox
                  key={name}
                  name="districts"
                  value={name}
                  checked={isChosen({ state, name })}
                  onChange={(event) =>
                    edit({
                      districts: event.target.checked
                        ? [...chosen, { state, name }]
                        : without({ state, name }),
                    })
                  }
                  label={`${name} (${pincodes(count)})`}
                />
              ))}
            </fieldset>
          )}
        </>
      )}
    </fieldset>
  )
}

function Pincodes({ draft, edit, mistake }: { draft: Draft; edit: Edit; mistake?: string }) {
  const { pincodes: found } = pincodesOf(draft.pincodes)
  return (
    <Field
      label={`Pincodes (${found.length.toLocaleString('en-IN')})`}
      hint={`Paste them from a courier's list, separated by spaces, commas or new lines. Up to ${MOST_PINCODES.toLocaleString('en-IN')}.`}
      error={mistake}
    >
      {(field) => (
        <Textarea
          {...field}
          name="pincodes"
          rows={4}
          value={draft.pincodes}
          onChange={(event) => edit({ pincodes: event.target.value })}
        />
      )}
    </Field>
  )
}

function Circles({
  draft,
  edit,
  mistakes,
}: {
  draft: Draft
  edit: Edit
  mistakes: Mistakes<DraftField>['fields']
}) {
  const circles = draft.circles
  const change = (at: number, circle: Partial<Draft['circles'][number]>) =>
    edit({ circles: circles.map((one, index) => (index === at ? { ...one, ...circle } : one)) })
  return (
    <div className="space-y-3">
      {circles.map((circle, at) => (
        <fieldset key={at} className="space-y-3 rounded-md border border-border p-4">
          <legend className="px-1 font-medium">Circle {at + 1}</legend>
          <Field
            label="Middle point"
            hint="Two numbers from a map, such as 28.61, 77.21: north first, then east."
            error={mistakes[`circles.${at}.point`]}
          >
            {(field) => (
              <Input
                {...field}
                name={`circles.${at}.point`}
                value={circle.point}
                onChange={(event) => change(at, { point: event.target.value })}
              />
            )}
          </Field>
          <Field label="Radius in km" hint="From 1 to 500." error={mistakes[`circles.${at}.km`]}>
            {(field) => (
              <div className="max-w-32">
                <Input
                  {...field}
                  name={`circles.${at}.km`}
                  inputMode="decimal"
                  value={circle.km}
                  onChange={(event) => change(at, { km: event.target.value })}
                />
              </div>
            )}
          </Field>
          <Button
            type="button"
            kind="ghost"
            onClick={() => edit({ circles: circles.filter((_, index) => index !== at) })}
          >
            Remove <span className="sr-only">circle {at + 1}</span>
          </Button>
        </fieldset>
      ))}
      {circles.length < MOST_CIRCLES ? (
        <Button
          type="button"
          kind="outline"
          onClick={() => edit({ circles: [...circles, { point: '', km: '' }] })}
        >
          Add a circle
        </Button>
      ) : (
        <p className="text-sm text-muted-foreground">An area has at most {MOST_CIRCLES} circles.</p>
      )}
    </div>
  )
}
