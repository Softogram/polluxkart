import { ImageResponse } from 'next/og'
import { LogoPicture } from '@/components/brand/Logo'

export const size = { width: 180, height: 180 }
export const contentType = 'image/png'

/**
 * The shop's icon on an iPhone's home screen, which cannot read the browser tab's SVG. It is painted while the
 * website is built, from the logo's own drawing, without round corners: an iPhone rounds them itself.
 */
export default function AppleIcon() {
  return new ImageResponse(<LogoPicture form="square" size={size.width} />, size)
}
