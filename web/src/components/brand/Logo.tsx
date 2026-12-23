import { useId, type SVGProps } from 'react'
import { SHOP_NAME, SHOP_NAME_IN_COLOURS } from '@/lib/shop'

const SIZES = {
  small: { icon: 28, text: 'text-lg' },
  default: { icon: 36, text: 'text-xl' },
  large: { icon: 48, text: 'text-2xl' },
  xlarge: { icon: 64, text: 'text-3xl' },
}

interface Props {
  size?: keyof typeof SIZES
  showText?: boolean
  className?: string
}

/**
 * The picture of the first version's logo, and the name of the shop beside it. The shapes and colours must not
 * change before #354 brings another logo, and this is the only place with colours of its own. Inside a link,
 * the link needs a name that says where it leads.
 */
export function Logo({ size = 'default', showText = true, className = '' }: Props) {
  const { icon, text } = SIZES[size]
  const [start, end] = SHOP_NAME_IN_COLOURS
  // A page shows the logo more than once, and each one needs gradients under names of its own.
  const id = useId()

  return (
    <div className={`flex items-center gap-2 ${className}`}>
      <LogoPicture
        id={id}
        size={icon}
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
  'role' | 'aria-label' | 'aria-hidden'
> {
  /** What the names of its gradients begin with, which no other picture on the page may have. */
  id: string
  size: number
}

/** The picture alone, also for the preview of a link (opengraph-image.tsx), where hooks do not work. */
export function LogoPicture({ id, size, ...rest }: PictureProps) {
  const [background, bag, accent] = [`${id}background`, `${id}bag`, `${id}accent`]

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 64 64"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className="shrink-0"
      {...rest}
    >
      <defs>
        <linearGradient
          id={background}
          x1="0"
          y1="0"
          x2="64"
          y2="64"
          gradientUnits="userSpaceOnUse"
        >
          <stop offset="0%" stopColor="hsl(174, 72%, 40%)" />
          <stop offset="100%" stopColor="hsl(174, 72%, 32%)" />
        </linearGradient>
        <linearGradient id={bag} x1="20" y1="8" x2="44" y2="48" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#FFFFFF" />
          <stop offset="100%" stopColor="#F0FDFA" />
        </linearGradient>
        <linearGradient id={accent} x1="44" y1="8" x2="56" y2="20" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="hsl(90, 60%, 55%)" />
          <stop offset="100%" stopColor="hsl(90, 60%, 45%)" />
        </linearGradient>
      </defs>

      <rect x="4" y="4" width="56" height="56" rx="14" fill={`url(#${background})`} />

      {/* The shopping bag: top, body and handle */}
      <path
        d="M22 18C22 14.6863 24.6863 12 28 12H36C39.3137 12 42 14.6863 42 18V20H22V18Z"
        fill={`url(#${bag})`}
        fillOpacity="0.9"
      />
      <rect x="20" y="20" width="24" height="30" rx="3" fill={`url(#${bag})`} fillOpacity="0.95" />
      <path
        d="M26 16V12C26 10.8954 26.8954 10 28 10H36C37.1046 10 38 10.8954 38 12V16"
        stroke={`url(#${bag})`}
        strokeWidth="2.5"
        strokeLinecap="round"
        fill="none"
      />

      {/* The K */}
      <path
        d="M28 28V42M28 35L36 28M32 35L36 42"
        stroke="hsl(174, 72%, 35%)"
        strokeWidth="2.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      />

      {/* The star */}
      <circle cx="50" cy="14" r="6" fill={`url(#${accent})`} />
      <path
        d="M50 10L51 13H54L51.5 15L52.5 18L50 16L47.5 18L48.5 15L46 13H49L50 10Z"
        fill="white"
        fillOpacity="0.95"
      />

      {/* The wheels, and a small sparkle */}
      <circle cx="26" cy="52" r="3" fill="white" fillOpacity="0.85" />
      <circle cx="38" cy="52" r="3" fill="white" fillOpacity="0.85" />
      <circle cx="48" cy="26" r="1.5" fill={`url(#${accent})`} fillOpacity="0.8" />
    </svg>
  )
}
