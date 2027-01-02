import { ArrowRight, Ellipsis, History } from 'lucide-react'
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
import { fileDayInIndia, readableDay, readableTime } from '@/lib/dates'
import { filtersIn } from '@/lib/filters'
import { SHOP_NAME } from '@/lib/shop'
import { AdminFrame } from '../AdminFrame'
import { CARDS, TABLE, TD, TH } from '../Look'
import { PageTitle } from '../PageTitle'
import {
  ACTIONS,
  GROUPS,
  actorOf,
  changeInWords,
  isAction,
  isLong,
  labelOf,
  oldAndNew,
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
  // After the address was read, so every visit reads the clock anew.
  const today = readableDay(new Date().toISOString())
  return (
    <AdminFrame>
      <PageTitle
        title="History of changes"
        line="Who changed what in the shop, and when. Nobody can change or delete what it says."
      />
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
              <p className="text-sm">
                {filters.has('older')
                  ? 'Earlier entries, the newest of them first'
                  : 'The newest first'}
              </p>
              {byDay(log.items).map(({ key, day, entries }) => (
                <Day
                  key={key}
                  id={key}
                  title={day === today ? `Today, ${day}` : day}
                  day={day}
                  entries={entries}
                  names={names}
                  filters={filters}
                />
              ))}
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

/** The entries of one page, day by day in India, in the order in which they came: the newest first. */
function byDay(entries: readonly Entry[]) {
  const days: { key: string; day: string; entries: Entry[] }[] = []
  for (const entry of entries) {
    const day = readableDay(entry.happenedAt)
    const last = days.at(-1)
    if (last?.day === day) last.entries.push(entry)
    else days.push({ key: `day-${fileDayInIndia(entry.happenedAt)}`, day, entries: [entry] })
  }
  return days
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
      className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-5"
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

interface DayProps {
  id: string
  title: string
  day: string
  entries: Entry[]
  names: ReadonlyMap<string, string>
  filters: URLSearchParams
}

/**
 * One day of the history (look B of #428): a table on a laptop, and the same entries as a list on a phone. Both have
 * one name, such as "Changes of 20 December 2026".
 */
function Day({ id, title, day, entries, names, filters }: DayProps) {
  const name = `Changes of ${day}`
  return (
    <section aria-labelledby={id} className="space-y-3">
      <h2 id={id} className="font-heading text-lg font-semibold">
        {title}
      </h2>
      <table className={TABLE}>
        <caption className="sr-only">{name}</caption>
        <thead>
          <tr>
            {['Time', 'Who', 'What happened', 'What changed'].map((head) => (
              <th key={head} scope="col" className={TH}>
                {head}
              </th>
            ))}
            <th scope="col" className={`${TH} text-right`}>
              More
            </th>
          </tr>
        </thead>
        <tbody>
          {entries.map((entry) => (
            <tr key={entry.id}>
              <td className={`${TD} whitespace-nowrap tabular-nums`}>
                {readableTime(entry.happenedAt)}
              </td>
              <td className={`${TD} font-medium wrap-anywhere`}>{actorOf(entry, names)}</td>
              <td className={`${TD} wrap-anywhere`}>
                <span className="block">{ACTIONS[entry.action].text}</span>
                <About entry={entry} />
              </td>
              <td className={`${TD} wrap-anywhere`}>
                <Changes entry={entry} />
              </td>
              <td className={`${TD} text-right`}>
                <More entry={entry} filters={filters} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <ol aria-label={name} className={CARDS}>
        {entries.map((entry) => (
          <Card key={entry.id} entry={entry} names={names} filters={filters} />
        ))}
      </ol>
    </section>
  )
}

interface EntryProps {
  entry: Entry
  filters: URLSearchParams
}

/** One entry on a phone, with everything that the table shows in its row and behind "More". */
function Card({ entry, names, filters }: EntryProps & { names: ReadonlyMap<string, string> }) {
  const { requestId } = entry
  return (
    <li className="space-y-2 p-4 text-sm wrap-anywhere">
      <div>
        <p className="font-medium">{ACTIONS[entry.action].text}</p>
        <p className="text-muted-foreground">
          {`${readableTime(entry.happenedAt)} · ${actorOf(entry, names)}`}
        </p>
      </div>
      <Changes entry={entry} />
      <p className="flex flex-wrap gap-x-6 empty:hidden">
        <About entry={entry} />
        <Everything entry={entry} filters={filters} />
      </p>
      {requestId && <p className="text-xs text-muted-foreground">{`Reference ${requestId}`}</p>}
    </li>
  )
}

/** What it was done to, with a link to its page when it has one. */
function About({ entry }: { entry: Entry }) {
  const about = subjectOf(entry)
  if (!about) return null
  return about.href ? (
    <TextLink href={about.href} standsAlone>
      {about.text}
    </TextLink>
  ) : (
    <span className="block">{about.text}</span>
  )
}

/** The link to every entry about the same thing, unless the page shows only those. */
function Everything({ entry: { subject }, filters }: EntryProps) {
  if (!subject || filters.has('subject')) return null
  return (
    <TextLink href={`/admin/audit?${new URLSearchParams({ subject })}` as Route} standsAlone>
      Everything done to it
    </TextLink>
  )
}

/** Each value that changed, the old one, an arrow and the new one in bold. */
function Changes({ entry: { action, changes } }: { entry: Entry }) {
  if (changes.length === 0) return <span className="text-muted-foreground">Nothing</span>
  return (
    <dl className="space-y-1">
      {changes.map((change) => (
        <div key={change.field} className="flex flex-wrap gap-x-2">
          <dt className="text-muted-foreground">{labelOf(change.field)}</dt>
          <dd>
            {isLong(change) ? (
              <LongChange action={action} change={change} />
            ) : (
              <OldAndNew action={action} change={change} />
            )}
          </dd>
        </div>
      ))}
    </dl>
  )
}

/** "from ₹1,299 to ₹1,199" for a screen reader; an arrow between the two for the eye. */
function OldAndNew({ action, change }: { action: Action; change: Difference }) {
  const { was, became } = oldAndNew(action, change)
  return (
    <>
      {was !== undefined && (
        <>
          <span className="sr-only">from </span>
          <Pieces pieces={[was]} />
          <span className="sr-only"> to </span>
          <ArrowRight aria-hidden className="mx-1 inline size-3.5" />
        </>
      )}
      <strong className="font-semibold">
        <Pieces pieces={[became]} />
      </strong>
    </>
  )
}

/**
 * What a row of the table keeps out of sight until it is asked for: the link to every entry about the same thing,
 * and the reference that support looks for. It opens in place, without JavaScript.
 */
function More({ entry, filters }: EntryProps) {
  const everything = entry.subject && !filters.has('subject')
  if (!everything && !entry.requestId) return null
  return (
    <details className="inline-block text-left">
      <summary className="ml-auto flex size-11 cursor-pointer items-center justify-center rounded-md hover:bg-accent hover:text-accent-foreground">
        <Ellipsis aria-hidden className="size-5" />
        <span className="sr-only">{`More about ${ACTIONS[entry.action].text.toLowerCase()} at ${readableTime(entry.happenedAt)}`}</span>
      </summary>
      <div className="mt-1 w-56 space-y-2 rounded-lg border border-border bg-card p-3 text-sm">
        <Everything entry={entry} filters={filters} />
        {entry.requestId && (
          <p className="text-muted-foreground wrap-anywhere">{`Reference ${entry.requestId}`}</p>
        )}
      </div>
    </details>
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
