import { z } from 'zod'

const decimal = /^(?:0|[1-9][0-9]{0,15})(?:\.[0-9]{1,8})?$/
export function validRuleValue(value: string, type: string) {
  if (!decimal.test(value) || !/[1-9]/.test(value)) return false
  if (type !== 'PERCENTAGE') return true
  const [integer, fraction = ''] = value.split('.')
  return integer.length < 3 || integer === '100' && !/[1-9]/.test(fraction)
}
export function validRuleMinimum(value: string) {
  return decimal.test(value) && (value.split('.')[1] ?? '').replace(/0+$/, '').length <= 6
}
export function validRulePriority(value: string) {
  return /^(?:0|[1-9][0-9]{0,3})$/.test(value) && Number(value) <= 1000
}
export function ruleReferenceValidation(includedText: string, excludedText: string) {
  const parse = (value: string) => value.trim() === '' ? [] : value.split(',').map(item => item.trim())
  const included = parse(includedText); const excluded = parse(excludedText)
  const valid = (items: string[]) => items.length <= 500 && items.every(item => z.uuid().safeParse(item).success)
    && new Set(items.map(item => item.toLowerCase())).size === items.length
  const excludedIds = new Set(excluded.map(item => item.toLowerCase()))
  const conflict = included.some(item => excludedIds.has(item.toLowerCase()))
  return { included: valid(included) && !conflict, excluded: valid(excluded) && !conflict }
}
