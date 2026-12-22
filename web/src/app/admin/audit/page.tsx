import { History } from 'lucide-react'
import type { Metadata, Route } from 'next'
import Form from 'next/form'
import type { ChosenFilter } from '@/components/states/ChosenFilters'
import { PageFailed } from '@/components/states/PageFailed'
import { Empty, NoMatches } from '@/components/states/States'
import { Button } from '@/components/ui/Button'
import { Field, Input, Select } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import { unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { readableDay, readableMoment } from '@/lib/dates'
import { filtersIn } from '@/lib/filters'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import {
  ACTIONS,
  GROUPS,
  actorOf,
  changeInWords,
  isAction,
  isLong,
  labelOf,
  pieceOf,
  subjectOf,
  type Action,
  type Difference,
  type Entry,
  type Piece,
} from './words'

export const metadata: Metadata = {
  title: 'History of changes',
  description: `Who changed what in ${SHOP_NAME}, and when, for the people who run it. Nobody can change it.`,
}

const KNOWN = { action: '', actor: '', subject: '', from: '', to: '', older: '' }

/**
 * Everything that the audit log holds, the newest first, to answer "who changed this, when, and what was it
 * before". It only reads: nothing here or anywhere else changes an entry.
 */
export default async function HistoryPage({ searchParams }: PageProps<'/admin/audit'>) {
  const filters = filtersIn(await searchParams, KNOWN)
  let found
  try {
    found = await read(filters)
  } catch (error) {
    return <PageFailed error={error} page={addressOf(filters)} />
  }

  const { log, admins, names } = found
  return (
    <AdminFrame>
      <h1 className="text-2xl font-bold">History of changes</h1>
      {log.items.length === 0 && filters.size === 0 ? (
        <Empty
          icon={History}
          title="Nothing written down yet"
          next={{ href: '/admin', text: 'To the admin area' }}
        >
          Every change that an admin makes shows up here, with who made it and when.
        </Empty>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            Who changed what in the shop, and when. Nobody can change or delete what it says.
          </p>
          <Filters filters={filters} admins={admins} names={names} />
          {filters.has('subject') && (
            <p className="text-sm">
              Only what was done to one thing.{' '}
              <TextLink href={addressOf(filters, 'subject')}>Show everything</TextLink>
            </p>
          )}
          {log.items.length === 0 ? (
            <NoMatches filters={inWords(filters, names)} withoutFilters="/admin/audit" />
          ) : (
            <>
              <p className="text-sm text-muted-foreground">
                {filters.has('older')
                  ? 'Earlier entries, the newest of them first'
                  : 'The newest first'}
              </p>
              <ol className="divide-y divide-border rounded-lg border border-border">
                {log.items.map((entry) => (
                  <Line key={entry.id} entry={entry} names={names} filters={filters} />
                ))}
              </ol>
              <nav aria-label="Pages of the history" className="flex flex-wrap gap-x-6 text-sm">
                {filters.has('older') && (
                  <TextLink href={addressOf(filters, 'older')} standsAlone>
                    Newest entries
                  </TextLink>
                )}
                {log.nextCursor && (
                  <TextLink href={addressOf(filters, 'older', log.nextCursor)} standsAlone>
                    Older entries
                  </TextLink>
                )}
              </nav>
            </>
          )}
        </>
      )}
    </AdminFrame>
  )
}

/**
 * One page of the log, the admins to choose from, and the names of everybody who made a change on it. Two
 * calls, and a third only for somebody who is no longer an admin.
 */
async function read(filters: URLSearchParams) {
  const action = filters.get('action')
  const [log, { items }] = await Promise.all([
    unwrap(
      serverApi.GET('/api/v1/admin/audit', {
        params: {
          query: {
            // Anything else is refused by the API, which says so on the page.
            action: (action ?? undefined) as Action | undefined,
            actor: filters.get('actor') ?? undefined,
            subject: filters.get('subject') ?? undefined,
            from: filters.get('from') ?? undefined,
            to: filters.get('to') ?? undefined,
            cursor: filters.get('older') ?? undefined,
          },
        },
      }),
    ),
    unwrap(
      serverApi.GET('/api/v1/admin/users', { params: { query: { role: 'ADMIN', size: 100 } } }),
    ),
  ])
  const admins = new Map(items.map(({ id, name, email }) => [id, name ?? email]))
  const others = [
    ...new Set(
      log.items.flatMap(({ actor, actorId }) =>
        actor === 'ADMIN' && actorId && !admins.has(actorId) ? [actorId] : [],
      ),
    ),
  ]
  const named =
    others.length === 0
      ? []
      : (
          await unwrap(
            serverApi.GET('/api/v1/admin/users/names', { params: { query: { id: others } } }),
          )
        ).items
  const names = new Map([...admins, ...named.map(({ id, name }): [string, string] => [id, name])])
  return { log, admins, names }
}

interface FiltersProps {
  filters: URLSearchParams
  admins: ReadonlyMap<string, string>
  names: ReadonlyMap<string, string>
}

function Filters({ filters, admins, names }: FiltersProps) {
  const actor = filters.get('actor')
  const people = [...admins].toSorted(([, one], [, other]) => one.localeCompare(other, 'en-IN'))
  if (actor && !admins.has(actor)) people.push([actor, names.get(actor) ?? 'Another account'])
  const subject = filters.get('subject')
  return (
    <Form
      // The fields begin anew when the filters were cleared.
      key={filters.toString()}
      action="/admin/audit"
      role="search"
      className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-4"
    >
      <Field label="What happened">
        {(field) => (
          <Select {...field} name="action" defaultValue={filters.get('action') ?? ''}>
            <option value="">Anything</option>
            {GROUPS.map((group) => (
              <optgroup key={group} label={group}>
                {Object.entries(ACTIONS).flatMap(([value, words]) =>
                  words.group === group ? (
                    <option key={value} value={value}>
                      {words.text}
                    </option>
                  ) : (
                    []
                  ),
                )}
              </optgroup>
            ))}
          </Select>
        )}
      </Field>
      <Field label="Who">
        {(field) => (
          <Select {...field} name="actor" defaultValue={actor ?? ''}>
            <option value="">Anybody</option>
            {people.map(([id, name]) => (
              <option key={id} value={id}>
                {name}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field label="From">
        {(field) => (
          <Input {...field} type="date" name="from" defaultValue={filters.get('from') ?? ''} />
        )}
      </Field>
      <Field label="Until">
        {(field) => (
          <Input {...field} type="date" name="to" defaultValue={filters.get('to') ?? ''} />
        )}
      </Field>
      {subject && <input type="hidden" name="subject" value={subject} />}
      <Button type="submit" kind="outline">
        Search
      </Button>
    </Form>
  )
}

interface LineProps {
  entry: Entry
  names: ReadonlyMap<string, string>
  filters: URLSearchParams
}

function Line({ entry, names, filters }: LineProps) {
  const { action, happenedAt, subject, changes, requestId } = entry
  const about = subjectOf(entry)
  const everything = subject && !filters.has('subject')
  return (
    <li className="space-y-2 px-4 py-3 wrap-anywhere">
      <div>
        <p className="font-medium">{ACTIONS[action].text}</p>
        <p className="text-sm text-muted-foreground">
          {`${readableMoment(happenedAt)} · ${actorOf(entry, names)}`}
        </p>
      </div>
      {changes.length > 0 && (
        <dl className="space-y-1 text-sm">
          {changes.map((change) => (
            <div key={change.field} className="sm:flex sm:gap-2">
              <dt className="font-medium">{labelOf(change.field)}</dt>
              <dd>
                {isLong(change) ? (
                  <LongChange action={action} change={change} />
                ) : (
                  <Pieces pieces={changeInWords(action, change)} />
                )}
              </dd>
            </div>
          ))}
        </dl>
      )}
      {(about || everything) && (
        <p className="flex flex-wrap gap-x-6 text-sm">
          {about &&
            (about.href ? (
              <TextLink href={about.href} standsAlone>
                {about.text}
              </TextLink>
            ) : (
              <span>{about.text}</span>
            ))}
          {everything && (
            <TextLink
              href={`/admin/audit?${new URLSearchParams({ subject })}` as Route}
              standsAlone
            >
              Everything done to it
            </TextLink>
          )}
        </p>
      )}
      {requestId && <p className="text-xs text-muted-foreground">{`Reference ${requestId}`}</p>}
    </li>
  )
}

/**
 * A description is too long for one line, so it opens on demand: what was added or deleted alone, and
 * otherwise the old above the new.
 */
function LongChange({ action, change }: { action: Action; change: Difference }) {
  const alone = changeInWords(action, change)
  if (alone.length === 1) {
    return (
      <details>
        <summary className="cursor-pointer">Show it</summary>
        <p className="mt-1">
          <Pieces pieces={alone} />
        </p>
      </details>
    )
  }
  return (
    <details>
      <summary className="cursor-pointer">Show what it was and what it became</summary>
      <p className="mt-1">
        <span className="font-medium">Before: </span>
        <Pieces pieces={[pieceOf(change.field, change.before)]} />
      </p>
      <p className="mt-1">
        <span className="font-medium">After: </span>
        <Pieces pieces={[pieceOf(change.field, change.after)]} />
      </p>
    </details>
  )
}

function Pieces({ pieces }: { pieces: Piece[] }) {
  return pieces.map((piece, index) =>
    typeof piece === 'string' ? (
      piece
    ) : (
      <TextLink key={index} href={piece.href}>
        {piece.text}
      </TextLink>
    ),
  )
}

/** This page with another value of one filter, or without it. */
function addressOf(filters: URLSearchParams, name?: string, value?: string): Route {
  const others = [...filters].filter(([other]) => other !== name)
  const kept = name !== undefined && value !== undefined ? [...others, [name, value]] : others
  const address = new URLSearchParams(kept)
  return address.size === 0 ? '/admin/audit' : `/admin/audit?${address}`
}

function inWords(filters: URLSearchParams, names: ReadonlyMap<string, string>): ChosenFilter[] {
  const words: Record<keyof typeof KNOWN, (value: string) => string> = {
    action: (action) => (isAction(action) ? ACTIONS[action].text : action),
    actor: (actor) => names.get(actor) ?? 'One account',
    subject: () => 'One thing',
    from: (day) => `From ${readableDay(day)}`,
    to: (day) => `Until ${readableDay(day)}`,
    older: () => 'Older entries',
  }
  return Object.entries(words).flatMap(([name, textOf]) => {
    const value = filters.get(name)
    return value === null ? [] : { text: textOf(value), without: addressOf(filters, name) }
  })
}
