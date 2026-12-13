import { lazy, Suspense } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import { inventoryText } from '../locales/en/inventory'
import { SignInPage } from '../features/access/SignInPage'

const InventoryRoute = lazy(() => import('../features/inventory/InventoryRoute').then(module => ({ default: module.InventoryRoute })))
const CatalogRoute = lazy(() => import('../features/catalog/CatalogRoute').then(module => ({ default: module.CatalogRoute })))
const PricingRoute = lazy(() => import('../features/pricing/PricingRoute').then(module => ({ default: module.PricingRoute })))

const CashRoute = lazy(() => import('../features/pos/CashRoute').then(module => ({ default: module.CashRoute })))

const HardwareRoute = lazy(() => import('../features/hardware/HardwareRoute').then(module => ({ default: module.HardwareRoute })))

export function App() {
  return (
    <Routes>
      <Route path="/app/hardware" element={<Suspense fallback={<main><p role="status">Loading receipt devices...</p></main>}><HardwareRoute /></Suspense>} />
      <Route path="/app/pos" element={<Suspense fallback={<main><p role="status">Loading cash workspace…</p></main>}><CashRoute /></Suspense>} />
      <Route path="/app/sign-in" element={<SignInPage />} />
      <Route path="/app/catalog/*" element={(
        <Suspense fallback={<main className="catalog-shell"><p role="status">Loading catalog workspace…</p></main>}>
          <CatalogRoute />
        </Suspense>
      )} />
      <Route path="/app/pricing/*" element={(
        <Suspense fallback={<main className="catalog-shell"><p role="status">Loading pricing workspace…</p></main>}>
          <PricingRoute />
        </Suspense>
      )} />
      <Route path="/app/inventory" element={(
        <Suspense fallback={<main className="catalog-shell"><p role="status">{inventoryText.session}</p></main>}>
          <InventoryRoute />
        </Suspense>
      )} />
      <Route path="*" element={<Navigate to="/app/sign-in" replace />} />
    </Routes>
  )
}
