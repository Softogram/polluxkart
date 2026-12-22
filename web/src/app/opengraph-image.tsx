import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { ImageResponse } from 'next/og'
import { LogoPicture } from '@/components/brand/Logo'
import { SHOP_NAME, SHOP_NAME_IN_COLOURS } from '@/lib/shop'

const WORDS = 'Electronics online in India'

export const alt = `The ${SHOP_NAME} logo, and the words "${WORDS}"`
export const size = { width: 1200, height: 630 }
export const contentType = 'image/png'

// The theme's foreground and primary, because a picture knows no style sheet. A test compares them.
const TEXT = 'hsl(200, 20%, 15%)'
const TEAL = 'hsl(174, 72%, 45%)'

/**
 * What apps such as WhatsApp show for a link to a page without a picture of its own. It is painted once, while
 * the website is built, so it always shows the name in shop.json.
 */
export default async function Image() {
  const [start, end] = SHOP_NAME_IN_COLOURS
  return new ImageResponse(
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        width: '100%',
        height: '100%',
        paddingTop: 160,
        background: 'white',
        borderBottom: `16px solid ${TEAL}`,
        fontFamily: 'Space Grotesk',
        color: TEXT,
      }}
    >
      <div style={{ display: 'flex', alignItems: 'center' }}>
        <LogoPicture id="preview" size={130} />
        <div style={{ display: 'flex', margin: '0 0 3px 29px', fontSize: 72, fontWeight: 700 }}>
          <span style={{ whiteSpace: 'pre' }}>{start}</span>
          {end && <span style={{ color: TEAL }}>{end}</span>}
        </div>
      </div>
      <div style={{ marginTop: 78, fontSize: 40 }}>{WORDS}</div>
    </div>,
    {
      ...size,
      fonts: [
        { name: 'Space Grotesk', weight: 400, data: await font('Regular') },
        { name: 'Space Grotesk', weight: 700, data: await font('Bold') },
      ],
    },
  )
}

/** The website's own font as a file, because the painter cannot read the kind that browsers get. */
const font = (weight: string) =>
  readFile(join(process.cwd(), `src/styles/space-grotesk/SpaceGrotesk-${weight}.ttf`))
