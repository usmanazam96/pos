import { useState } from 'react'
import { CatalogHistoryEntry } from '../../api/catalog'
import { historyText as text } from '../../locales/en/catalogHistory'

function recordedValue(value: unknown): string {
  if (value === null) return text.notSet
  if (value === undefined) return text.notRecorded
  return JSON.stringify(value, null, 2) ?? text.notRecorded
}

function fieldLabel(field: string): string {
  return Object.prototype.hasOwnProperty.call(text.fields, field) ? text.fields[field] : field
}

/** Shows owner-projected historical values; never resolves references or reinterprets them as current state. */
export function CatalogHistoryList({ entries, idPrefix }: { entries: CatalogHistoryEntry[]; idPrefix: string }) {
  const [expanded, setExpanded] = useState<string | null>(null)
  if (entries.length === 0) return <p>{text.empty}</p>
  return <ol className="catalog-history">
    {entries.map(entry => {
      const open = expanded === entry.id
      const buttonId = `${idPrefix}-${entry.id}-toggle`
      const panelId = `${idPrefix}-${entry.id}-changes`
      return <li key={entry.id}>
        <strong>{entry.action}</strong> · <time dateTime={entry.at}>{entry.at}</time> · v{entry.toVersion}
        {!open && entry.safeReason && <p>{entry.safeReason}</p>}
        {entry.changes.length > 0 && <p>{text.changed}: {entry.changes.map(change => fieldLabel(change.field)).join(', ')}</p>}
        <button type="button" id={buttonId} aria-expanded={open} aria-controls={panelId}
          aria-label={`${open ? text.close : text.open} for ${text.revision} ${entry.toVersion}`}
          onClick={() => setExpanded(open ? null : entry.id)}>{open ? text.close : text.open}</button>
        {open && <section id={panelId} aria-labelledby={buttonId} className="catalog-history-review">
          <dl>
            <dt>{text.revisionRange}</dt><dd>{entry.fromVersion === null ? text.created : `v${entry.fromVersion}`} → v{entry.toVersion}</dd>
            <dt>{text.actor}</dt><dd><bdi dir="ltr">{entry.actorRef.sourceType}: {entry.actorRef.sourceId}</bdi></dd>
            <dt>{text.reason}</dt><dd><bdi>{entry.safeReason ?? text.noReason}</bdi></dd>
          </dl>
          <p>{text.referenceOnly}</p><p>{text.recorded}</p>
          {entry.changes.length === 0 ? <p>{text.noChanges}</p> : <div className="catalog-history-table-scroll" tabIndex={0} role="region" aria-label={text.caption}>
            <table className="catalog-history-table">
              <caption>{text.caption} · v{entry.toVersion}</caption>
              <thead><tr><th scope="col">{text.field}</th><th scope="col">{text.before}</th><th scope="col">{text.after}</th></tr></thead>
              <tbody>{entry.changes.map((change, index) => <tr key={`${change.field}:${index}`}>
                <th scope="row"><bdi>{fieldLabel(change.field)}</bdi></th>
                <td><pre dir="auto" tabIndex={0}>{recordedValue(change.before)}</pre></td>
                <td><pre dir="auto" tabIndex={0}>{recordedValue(change.after)}</pre></td>
              </tr>)}</tbody>
            </table>
          </div>}
        </section>}
      </li>
    })}
  </ol>
}
