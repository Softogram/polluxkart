import {
  AirVent,
  BatteryCharging,
  Cable,
  Camera,
  Cctv,
  Fan,
  Gamepad2,
  HardDrive,
  Headphones,
  HouseWifi,
  Keyboard,
  Laptop,
  type LucideIcon,
  Microwave,
  Monitor,
  Package,
  Printer,
  PlugZap,
  Refrigerator,
  Router,
  Smartphone,
  Speaker,
  Tablet,
  Tv,
  WashingMachine,
  Watch,
} from 'lucide-react'
import type { components } from './api/schema'

/** What the icon of a category shows, in the API's words, such as PHONE. */
export type CategoryIcon = NonNullable<components['schemas']['CategoryView']['icon']>

/**
 * The 24 icons that a category at the top can have, each with its drawing and its words (#436). The names are
 * ours, so a new name of a drawing in Lucide changes nothing that is stored.
 */
export const ICONS: Readonly<Record<CategoryIcon, { Drawing: LucideIcon; words: string }>> = {
  PHONE: { Drawing: Smartphone, words: 'Phones' },
  TABLET: { Drawing: Tablet, words: 'Tablets' },
  LAPTOP: { Drawing: Laptop, words: 'Laptops' },
  COMPUTER: { Drawing: Monitor, words: 'Desktops and monitors' },
  HEADPHONES: { Drawing: Headphones, words: 'Headphones and earbuds' },
  SPEAKER: { Drawing: Speaker, words: 'Speakers' },
  TELEVISION: { Drawing: Tv, words: 'Televisions' },
  CAMERA: { Drawing: Camera, words: 'Cameras' },
  GAMING: { Drawing: Gamepad2, words: 'Gaming' },
  SMARTWATCH: { Drawing: Watch, words: 'Smartwatches and bands' },
  CHARGER: { Drawing: PlugZap, words: 'Chargers' },
  POWER_BANK: { Drawing: BatteryCharging, words: 'Power banks' },
  CABLE: { Drawing: Cable, words: 'Cables' },
  STORAGE: { Drawing: HardDrive, words: 'Storage' },
  NETWORKING: { Drawing: Router, words: 'Networking' },
  PRINTER: { Drawing: Printer, words: 'Printers' },
  KEYBOARD: { Drawing: Keyboard, words: 'Keyboards and mice' },
  SMART_HOME: { Drawing: HouseWifi, words: 'Smart home' },
  SECURITY_CAMERA: { Drawing: Cctv, words: 'Security cameras' },
  KITCHEN: { Drawing: Microwave, words: 'Kitchen appliances' },
  REFRIGERATOR: { Drawing: Refrigerator, words: 'Refrigerators' },
  WASHING_MACHINE: { Drawing: WashingMachine, words: 'Washing machines' },
  AIR_CONDITIONER: { Drawing: AirVent, words: 'Air conditioners and coolers' },
  FAN: { Drawing: Fan, words: 'Fans' },
}

/** In the order of the list in admin, which is the order of the design. */
export const ICON_NAMES = Object.keys(ICONS) as CategoryIcon[]

/** What stands in for a category without a picture or an icon. */
export const PARCEL: LucideIcon = Package

/** The drawing of an icon, and the parcel for none. */
export const iconOf = (name: CategoryIcon | null | undefined): LucideIcon =>
  name ? ICONS[name].Drawing : PARCEL
