import { z } from 'zod'
import { catalogMessages } from '../../locales/en/catalog'

export type ProductNameFields = { name: string; nameUr: string }
export type ProductNames = Partial<Record<'en' | 'ur', string>>

function hasInvalidCodePoint(value: string) {
  for (const character of value) {
    const codePoint = character.codePointAt(0)!
    if (codePoint <= 0x1f || (codePoint >= 0x7f && codePoint <= 0x9f)
      || (codePoint >= 0xd800 && codePoint <= 0xdfff)) return true
  }
  return false
}

const productNameSchema = z.string().transform((value, context) => {
  if (hasInvalidCodePoint(value)) {
    context.addIssue({ code: 'custom', message: catalogMessages.products.nameInvalid })
    return value
  }

  const normalized = value.normalize('NFC').replace(/^\p{Z}+|\p{Z}+$/gu, '')
  if (hasInvalidCodePoint(normalized)) {
    context.addIssue({ code: 'custom', message: catalogMessages.products.nameInvalid })
    return normalized
  }
  if (normalized.length > 200) {
    context.addIssue({ code: 'custom', message: catalogMessages.products.nameTooLong })
  }
  return normalized
})

export function productNameFormSchema<T extends z.ZodRawShape>(fields: T) {
  return z.object({ ...fields, name: productNameSchema, nameUr: productNameSchema }).superRefine((values, context) => {
    const names = values as unknown as ProductNameFields
    if (!names.name && !names.nameUr) {
      context.addIssue({ code: 'custom', path: ['name'], message: catalogMessages.products.nameRequired })
    }
  })
}

export const productNameFieldsSchema = productNameFormSchema({})

export function toProductNames(fields: ProductNameFields): ProductNames {
  const names: ProductNames = {}
  if (fields.name) names.en = fields.name
  if (fields.nameUr) names.ur = fields.nameUr
  return names
}
