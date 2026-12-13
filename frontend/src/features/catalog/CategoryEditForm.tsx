import { useEffect, useMemo, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { CategoryReplacement, Master } from '../../api/catalog'
import { catalogMessages as messages } from '../../locales/en/catalog'

const uuidSchema = z.uuid()

type CategoryFormValues = { name: string; parentId: string; reason: string }

function categorySchema(categoryId: string) {
  return z.object({
    name: z.string().trim().min(1, messages.validation.required).max(200, messages.masters.categoryEdit.nameTooLong),
    parentId: z.string().trim().refine(value => value === '' || uuidSchema.safeParse(value).success, messages.validation.uuid),
    reason: z.string().trim().min(1, messages.validation.required).max(500, messages.masters.categoryEdit.reasonTooLong),
  }).superRefine((value, context) => {
    if (value.parentId.toLowerCase() === categoryId.toLowerCase()) {
      context.addIssue({ code: 'custom', path: ['parentId'], message: messages.masters.categoryEdit.selfParent })
    }
  })
}

function valuesFrom(master: Master): CategoryFormValues {
  return { name: master.names.en ?? '', parentId: master.parentId ?? '', reason: '' }
}

export function CategoryEditForm({ master, etag, reloadToken, disabled, onSubmit }:
  { master: Master; etag: string; reloadToken: number; disabled: boolean; onSubmit: (value: CategoryReplacement, etag: string) => void }) {
  const schema = useMemo(() => categorySchema(master.id), [master.id])
  const { register, handleSubmit, reset, formState: { errors, isSubmitting } } = useForm<CategoryFormValues>({
    resolver: zodResolver(schema), defaultValues: valuesFrom(master),
  })
  const latest = useRef({ master, etag })
  latest.current = { master, etag }
  const lastReloadToken = useRef(reloadToken)
  const [baselineEtag, setBaselineEtag] = useState(etag)

  useEffect(() => {
    if (lastReloadToken.current === reloadToken) return
    lastReloadToken.current = reloadToken
    reset(valuesFrom(latest.current.master))
    setBaselineEtag(latest.current.etag)
  }, [reloadToken, reset])

  function save(values: CategoryFormValues) {
    onSubmit({
      name: values.name.trim(),
      parentId: values.parentId.trim() || null,
      reason: values.reason.trim(),
    }, baselineEtag)
  }

  return (
    <form className="catalog-form" onSubmit={handleSubmit(save)}>
      <h4>{messages.masters.categoryEdit.title}</h4>
      <p>{messages.masters.categoryEdit.baseline} {baselineEtag}</p>
      <label htmlFor="category-edit-name">{messages.masters.categoryEdit.name}</label>
      <input id="category-edit-name" maxLength={200} {...register('name')} />
      {errors.name?.message && <p className="field-error" role="alert">{errors.name.message}</p>}
      <label htmlFor="category-edit-parent">{messages.masters.categoryEdit.parent}</label>
      <input id="category-edit-parent" placeholder={messages.masters.categoryEdit.root} {...register('parentId')} />
      <p>{messages.masters.categoryEdit.parentHint}</p>
      {errors.parentId?.message && <p className="field-error" role="alert">{errors.parentId.message}</p>}
      <label htmlFor="category-edit-reason">{messages.masters.categoryEdit.reason}</label>
      <textarea id="category-edit-reason" maxLength={500} {...register('reason')} />
      {errors.reason?.message && <p className="field-error" role="alert">{errors.reason.message}</p>}
      <button type="submit" disabled={disabled || isSubmitting}>{messages.masters.categoryEdit.save}</button>
    </form>
  )
}
