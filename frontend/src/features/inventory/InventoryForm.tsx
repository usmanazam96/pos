import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { inventoryText as text } from '../../locales/en/inventory'

export type InventoryField = keyof typeof text.fields
export function InventoryForm({ title, fields, schema, disabled, onSubmit, submitLabel = text.submit }: {
  title: string; fields: InventoryField[]; schema: z.ZodType<Record<string, string>>; disabled: boolean;
  onSubmit: (body: Record<string, string>) => void; submitLabel?: string
}) {
  const { register, handleSubmit, setError, clearErrors, setFocus, formState: { errors } } = useForm<Record<string, string>>({
    defaultValues: Object.fromEntries(fields.map(field => [field, ''])),
  })
  const [confirmed, setConfirmed] = useState(false)
  const [confirmationError, setConfirmationError] = useState(false)
  return <form aria-label={title} onSubmit={handleSubmit(values => {
    if (disabled) return
    clearErrors(); const parsed = schema.safeParse(values)
    if (!parsed.success) {
      for (const issue of parsed.error.issues) setError(String(issue.path[0]), { message: text.invalid })
      setFocus(String(parsed.error.issues[0].path[0])); return
    }
    if (!confirmed) { setConfirmationError(true); return }
    setConfirmationError(false); setConfirmed(false); onSubmit(parsed.data)
  })}>
    <fieldset disabled={disabled}>
      <legend>{title}</legend>
      {fields.map(field => <label key={field} className="inventory-field">
        {text.fields[field]}
        {field === 'type' ? <select {...register(field)} aria-invalid={!!errors[field]} onChange={event => {
          void register(field).onChange(event); setConfirmed(false)
        }}><option value="">—</option>{Object.entries(text.types).map(([value, label]) => <option value={value} key={value}>{label}</option>)}</select>
          : <input {...register(field)} type="text" autoComplete="off" dir={['baseQuantity', 'totalCostPkr', 'maximumBranchValuePkr', 'locationId', 'variantId', 'timezone', 'code'].includes(field) ? 'ltr' : undefined}
            inputMode={['baseQuantity', 'totalCostPkr', 'maximumBranchValuePkr'].includes(field) ? 'decimal' : undefined}
            aria-invalid={!!errors[field]} onChange={event => { void register(field).onChange(event); setConfirmed(false) }} />}
        {errors[field] && <span role="alert">{text.invalid}</span>}
      </label>)}
      <label><input type="checkbox" checked={confirmed} onChange={event => { setConfirmed(event.target.checked); setConfirmationError(false) }} />{text.confirmed}</label>
      {confirmationError && <p role="alert">{text.confirmRequired}</p>}
      <button type="submit">{submitLabel}</button>
    </fieldset>
  </form>
}
