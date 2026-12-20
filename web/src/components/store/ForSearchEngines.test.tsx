import { renderToStaticMarkup } from 'react-dom/server'
import { expect, it } from 'vitest'
import { ForSearchEngines } from './ForSearchEngines'

// The browser ends a block at the first "</script>", whatever stands around it.
it.each(['A56 </script><script>alert(1)</script>', '<!--<script>', 'A & B "C" \\ \u2028 <', '₹'])(
  'keeps a name as it is, and inside its block (%s)',
  (name) => {
    const html = renderToStaticMarkup(<ForSearchEngines data={{ name }} />)

    const [, text] = /^<script type="application\/ld\+json">([^<]*)<\/script>$/.exec(html)!
    expect(JSON.parse(text!)).toEqual({ name })
  },
)
