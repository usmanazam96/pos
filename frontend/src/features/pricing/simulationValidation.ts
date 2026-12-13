import { z } from 'zod'

export function validSimulationId(value: string) { return z.uuid().safeParse(value.trim()).success }
export function validSimulationQuantity(value: string) {
  return /^(?:0|[1-9][0-9]{0,15})(?:\.[0-9]{1,8})?$/.test(value) && /[1-9]/.test(value)
}
