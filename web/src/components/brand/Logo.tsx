import type { SVGProps } from 'react'
import { SHOP_NAME, SHOP_NAME_IN_COLOURS } from '@/lib/shop'

const SIZES = {
  small: { icon: 28, text: 'text-lg' },
  default: { icon: 36, text: 'text-xl' },
  large: { icon: 48, text: 'text-2xl' },
  xlarge: { icon: 64, text: 'text-3xl' },
}

/**
 * Three colours of the theme, as a picture writes them: a picture file knows no style sheet. They are
 * --foreground, --primary and --accent of globals.css, and a test compares them.
 */
const INK = '#1f292e'
const TEAL = '#20c5b5'
const LIME = '#80cc33'

/**
 * The forms of the power p, which the owner chose on 2026-12-24 (#354): what stands behind it, and the colour
 * of the p and of its dot. A new form takes these colours only.
 */
export const FORMS = {
  /** On a tile of ink: the header, the footer, admin, the browser tab, emails and the preview of a link. */
  tile: { ground: 'tile', p: TEAL, dot: LIME },
  /** The tile's square without its round corners, for iPhones, which round the corners themselves. */
  square: { ground: 'square', p: TEAL, dot: LIME },
  /** On a dark band, without the tile. */
  onDark: { ground: 'none', p: TEAL, dot: LIME },
  /** On white, without the tile. */
  onWhite: { ground: 'none', p: INK, dot: TEAL },
  /** In one colour, for the invoice and for print. */
  oneColour: { ground: 'none', p: INK, dot: INK },
} as const

export type Form = keyof typeof FORMS

interface Props {
  size?: keyof typeof SIZES
  showText?: boolean
  className?: string
}

/**
 * The power p on its tile, and the shop's name beside it. This is the only place with colours of its own.
 * Inside a link, the link needs a name that says where it leads.
 */
export function Logo({ size = 'default', showText = true, className = '' }: Props) {
  const { icon, text } = SIZES[size]
  const [start, end] = SHOP_NAME_IN_COLOURS

  return (
    <div className={`flex items-center gap-2 ${className}`}>
      <LogoPicture
        size={icon}
        className="shrink-0"
        {...(showText ? { 'aria-hidden': true } : { role: 'img', 'aria-label': SHOP_NAME })}
      />

      {showText && (
        <span className={`font-heading font-bold ${text}`}>
          <span className="text-foreground">{start}</span>
          {end && <span className="text-primary">{end}</span>}
        </span>
      )}
    </div>
  )
}

interface PictureProps extends Pick<
  SVGProps<SVGSVGElement>,
  'role' | 'aria-label' | 'aria-hidden' | 'className'
> {
  form?: Form
  size: number
}

/**
 * The drawing alone. It names nothing inside itself, so any number of copies can stand on one page. It is
 * also painted into the preview of a link and the icon for iPhones, where hooks do not work, and make logo
 * writes it into the files that cannot draw it themselves (web/tests/logo-files.test.tsx).
 */
export function LogoPicture({ form = 'tile', size, ...rest }: PictureProps) {
  const { ground, p, dot } = FORMS[form]

  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      width={size}
      height={size}
      viewBox={ground === 'square' ? '4 4 56 56' : '0 0 64 64'}
      {...rest}
    >
      {ground !== 'none' && (
        <rect
          x="4"
          y="4"
          width="56"
          height="56"
          rx={ground === 'tile' ? 14 : undefined}
          fill={INK}
        />
      )}
      {/* A power button's ring, open at the top, and its stem down the left side make the p. */}
      <path
        d="M26.97 17.08 A12 12 0 1 0 43.03 17.08"
        fill="none"
        stroke={p}
        strokeWidth="7"
        strokeLinecap="round"
      />
      <path d="M23 26 V51" fill="none" stroke={p} strokeWidth="7" strokeLinecap="round" />
      {/* The dot in the ring's gap is the star that the shop is named after, switched on. */}
      <circle cx="35" cy="14" r="3.3" fill={dot} />
    </svg>
  )
}
