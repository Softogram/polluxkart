import type { components } from './api/schema'

export type Address = components['schemas']['AddressView']
type State = Address['state']

/** A state that the API knows and that is missing here fails the type check. */
export const STATES: Record<State, string> = {
  ANDAMAN_AND_NICOBAR_ISLANDS: 'Andaman and Nicobar Islands',
  ANDHRA_PRADESH: 'Andhra Pradesh',
  ARUNACHAL_PRADESH: 'Arunachal Pradesh',
  ASSAM: 'Assam',
  BIHAR: 'Bihar',
  CHANDIGARH: 'Chandigarh',
  CHHATTISGARH: 'Chhattisgarh',
  DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU: 'Dadra and Nagar Haveli and Daman and Diu',
  DELHI: 'Delhi',
  GOA: 'Goa',
  GUJARAT: 'Gujarat',
  HARYANA: 'Haryana',
  HIMACHAL_PRADESH: 'Himachal Pradesh',
  JAMMU_AND_KASHMIR: 'Jammu and Kashmir',
  JHARKHAND: 'Jharkhand',
  KARNATAKA: 'Karnataka',
  KERALA: 'Kerala',
  LADAKH: 'Ladakh',
  LAKSHADWEEP: 'Lakshadweep',
  MADHYA_PRADESH: 'Madhya Pradesh',
  MAHARASHTRA: 'Maharashtra',
  MANIPUR: 'Manipur',
  MEGHALAYA: 'Meghalaya',
  MIZORAM: 'Mizoram',
  NAGALAND: 'Nagaland',
  ODISHA: 'Odisha',
  PUDUCHERRY: 'Puducherry',
  PUNJAB: 'Punjab',
  RAJASTHAN: 'Rajasthan',
  SIKKIM: 'Sikkim',
  TAMIL_NADU: 'Tamil Nadu',
  TELANGANA: 'Telangana',
  TRIPURA: 'Tripura',
  UTTAR_PRADESH: 'Uttar Pradesh',
  UTTARAKHAND: 'Uttarakhand',
  WEST_BENGAL: 'West Bengal',
}

/** The lines as they stand on a parcel. */
export function linesOf(
  address: Pick<Address, 'line1' | 'line2' | 'landmark' | 'city' | 'pincode' | 'state'>,
): string[] {
  const { line1, line2, landmark, city, pincode, state } = address
  return [line1, line2, landmark, `${city} ${pincode}`, STATES[state]].filter(
    (line): line is string => Boolean(line),
  )
}

/** 98765 43210 is easier to read than ten digits in a row. */
export const readablePhone = (phone: string) => `${phone.slice(0, 5)} ${phone.slice(5)}`
