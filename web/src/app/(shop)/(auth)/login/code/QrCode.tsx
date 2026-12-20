import encodeQR from 'qr'

/** A picture that a phone's camera reads. It is made here, so the text goes to no other service. */
export function QrCode({ text, label }: { text: string; label: string }) {
  // The standard asks for four white squares on each side.
  const rows = encodeQR(text, 'raw', { border: 4 })
  const path = rows
    .flatMap((row, y) => row.map((dark, x) => (dark ? `M${x} ${y}h1v1h-1z` : '')))
    .join('')
  return (
    <svg
      role="img"
      aria-label={label}
      viewBox={`0 0 ${rows.length} ${rows.length}`}
      className="size-56 bg-background text-foreground"
      shapeRendering="crispEdges"
    >
      <path d={path} fill="currentColor" />
    </svg>
  )
}
