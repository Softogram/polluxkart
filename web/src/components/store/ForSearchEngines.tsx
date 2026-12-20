/**
 * Data that nobody sees and search engines read. It is no program, so no browser runs it. "<" is written in
 * another way, because a name with "</script>" in it would end the block, and what follows would be a part of
 * the page.
 */
export function ForSearchEngines({ data }: { data: object }) {
  return (
    <script
      type="application/ld+json"
      dangerouslySetInnerHTML={{ __html: JSON.stringify(data).replace(/</g, '\\u003c') }}
    />
  )
}
