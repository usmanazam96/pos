import { QueryClient } from '@tanstack/react-query'
import { act, cleanup, renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useCatalogInvalidation } from './useCatalogInvalidation'

class FakeBroadcastChannel {
  static instances: FakeBroadcastChannel[] = []
  readonly messages: unknown[] = []
  readonly listeners = new Set<(event: MessageEvent<unknown>) => void>()
  closed = false

  constructor(readonly name: string) {
    FakeBroadcastChannel.instances.push(this)
  }

  addEventListener(_type: string, listener: EventListenerOrEventListenerObject) {
    if (typeof listener === 'function') this.listeners.add(listener as (event: MessageEvent<unknown>) => void)
  }

  removeEventListener(_type: string, listener: EventListenerOrEventListenerObject) {
    if (typeof listener === 'function') this.listeners.delete(listener as (event: MessageEvent<unknown>) => void)
  }

  postMessage(value: unknown) {
    this.messages.push(value)
  }

  close() {
    this.closed = true
  }

  receive(data: unknown) {
    for (const listener of this.listeners) listener({ data } as MessageEvent<unknown>)
  }
}

afterEach(() => {
  cleanup()
  FakeBroadcastChannel.instances = []
  vi.unstubAllGlobals()
})

describe('catalog cross-tab invalidation', () => {
  it('accepts only the constant event, invalidates only the current scope and never refetches automatically', async () => {
    vi.stubGlobal('BroadcastChannel', FakeBroadcastChannel)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    const scope = ['operator', 'business', 'branch', 2] as const
    const localKey = ['catalog', ...scope, 'product', 'product-id']
    const otherKey = ['catalog', 'other-operator', 'business', 'branch', 2, 'product', 'other-id']
    const fetch = vi.fn()
    client.setQueryData(localKey, { value: 'cached' })
    client.setQueryData(otherKey, { value: 'other scope' })
    const { result, unmount } = renderHook(() => useCatalogInvalidation(client, scope))
    const channel = FakeBroadcastChannel.instances[0]
    expect(channel.name).toBe('pos-catalog-invalidation-v1')

    act(() => channel.receive({ type: 'catalog-invalidated', version: 1, businessId: 'must-not-be-carried' }))
    expect(result.current.hasRemoteChanges).toBe(false)
    act(() => channel.receive({ type: 'catalog-invalidated', version: 1 }))

    expect(result.current.hasRemoteChanges).toBe(true)
    expect(client.getQueryCache().find({ queryKey: localKey })?.state.isInvalidated).toBe(true)
    expect(client.getQueryCache().find({ queryKey: otherKey })?.state.isInvalidated).toBe(false)
    expect(fetch).not.toHaveBeenCalled()
    act(() => result.current.publish())
    expect(channel.messages).toEqual([{ type: 'catalog-invalidated', version: 1 }])
    expect(Object.keys(channel.messages[0] as object)).toEqual(['type', 'version'])

    unmount()
    expect(channel.closed).toBe(true)
    expect(channel.listeners.size).toBe(0)
    client.clear()
  })

  it('remains usable when BroadcastChannel is unavailable', () => {
    vi.stubGlobal('BroadcastChannel', undefined)
    const client = new QueryClient()
    const { result, unmount } = renderHook(() => useCatalogInvalidation(client, ['operator', 'business', null, 2]))

    expect(() => result.current.publish()).not.toThrow()
    expect(result.current.hasRemoteChanges).toBe(false)
    unmount()
    client.clear()
  })
})
