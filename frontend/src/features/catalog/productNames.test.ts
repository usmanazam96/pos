import { describe, expect, it } from 'vitest'
import { productNameFieldsSchema, toProductNames } from './productNames'

describe('product name contract', () => {
  it.each([
    [{ name: 'Rice', nameUr: '' }, { en: 'Rice' }],
    [{ name: '', nameUr: 'چاول' }, { ur: 'چاول' }],
    [{ name: 'Rice', nameUr: 'چاول' }, { en: 'Rice', ur: 'چاول' }],
  ])('serializes supplied locales without inventing a translation', (fields, expected) => {
    const parsed = productNameFieldsSchema.parse(fields)
    expect(toProductNames(parsed)).toEqual(expected)
  })

  it('rejects two blank names and places the issue on the English field for focus', () => {
    const parsed = productNameFieldsSchema.safeParse({ name: ' \u00a0\u2003', nameUr: '' })
    expect(parsed.success).toBe(false)
    if (!parsed.success) expect(parsed.error.issues[0]).toMatchObject({ path: ['name'], message: expect.any(String) })
  })

  it('normalizes NFC and trims the backend Unicode separator set', () => {
    expect(productNameFieldsSchema.parse({ name: '\u00a0e\u0301\u3000', nameUr: '' }).name).toBe('é')
    expect(productNameFieldsSchema.parse({ name: '\uFEFFRice\uFEFF', nameUr: '' }).name).toBe('\uFEFFRice\uFEFF')
  })

  it('validates normalized UTF-16 length at the 200-unit boundary', () => {
    expect(productNameFieldsSchema.safeParse({ name: 'a'.repeat(200), nameUr: '' }).success).toBe(true)
    expect(productNameFieldsSchema.safeParse({ name: 'a'.repeat(201), nameUr: '' }).success).toBe(false)
    expect(productNameFieldsSchema.safeParse({ name: '😀'.repeat(100), nameUr: '' }).success).toBe(true)
    expect(productNameFieldsSchema.safeParse({ name: '😀'.repeat(101), nameUr: '' }).success).toBe(false)
    expect(productNameFieldsSchema.safeParse({ name: 'e\u0301'.repeat(200), nameUr: '' }).success).toBe(true)
  })

  it.each(['\u0007', '\u0085', '\uD800', '\uDC00'])('rejects controls and malformed surrogate strings: %p', value => {
    expect(productNameFieldsSchema.safeParse({ name: value, nameUr: 'چاول' }).success).toBe(false)
  })

  it('preserves Urdu joiners and internal spacing', () => {
    const name = 'لا\u200dزم  چاول'
    expect(productNameFieldsSchema.parse({ name: '', nameUr: name }).nameUr).toBe(name)
  })
})
