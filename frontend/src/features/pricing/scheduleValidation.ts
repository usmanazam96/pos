import { z } from 'zod'

export function validSchedulePrice(value: string) {
  return /^(?:0|[1-9][0-9]{0,15})(?:\.[0-9]{1,8})?$/.test(value)
}
export function validScheduleReference(value: string) { return z.uuid().safeParse(value.trim()).success }
