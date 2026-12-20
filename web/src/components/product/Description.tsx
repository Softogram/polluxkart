import { Fragment, type ReactNode } from 'react'

type Block = { kind: 'list' | 'lines' | 'heading'; lines: string[] }

/**
 * What an admin wrote about a product. An empty line begins a new paragraph, "- " an entry of a list, and
 * "# " a heading, and **two stars** make words bold. Anything else is text, so nothing that somebody types
 * can become a part of the page that does something.
 */
export function Description({ text }: { text: string }) {
  return (
    <div className="space-y-4 text-sm break-words">
      {blocksIn(text).map(({ kind, lines }, index) => {
        if (kind === 'heading') {
          return (
            <h3 key={index} className="text-base font-semibold">
              {withBold(lines.join(' '))}
            </h3>
          )
        }
        if (kind === 'list') {
          return (
            <ul key={index} className="list-disc space-y-1 pl-5">
              {lines.map((line, entry) => (
                <li key={entry}>{withBold(line)}</li>
              ))}
            </ul>
          )
        }
        return (
          <p key={index}>
            {lines.map((line, number) => (
              <Fragment key={number}>
                {number > 0 && <br />}
                {withBold(line)}
              </Fragment>
            ))}
          </p>
        )
      })}
    </div>
  )
}

function blocksIn(text: string): Block[] {
  const blocks: Block[] = []
  let isNew = true
  for (const line of text.split(/\r?\n/).map((raw) => raw.trim())) {
    const [, sign, words] = /^(-|#{1,6})\s+(.+)$/.exec(line) ?? [, '', line]
    const kind = sign === '' ? 'lines' : sign === '-' ? 'list' : 'heading'
    const last = blocks.at(-1)
    if (words === '') isNew = true
    else {
      if (!isNew && kind !== 'heading' && last?.kind === kind) last.lines.push(words)
      else blocks.push({ kind, lines: [words] })
      isNew = false
    }
  }
  return blocks
}

/** Every second part stood between two pairs of stars. */
function withBold(line: string): ReactNode {
  const parts = line.split(/\*\*(.+?)\*\*/)
  return parts.map((part, index) =>
    index % 2 === 1 ? <strong key={index}>{part}</strong> : <Fragment key={index}>{part}</Fragment>,
  )
}
