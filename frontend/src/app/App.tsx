import { Navigate, Route, Routes } from 'react-router-dom'
import { SignInPage } from '../features/access/SignInPage'

export function App() {
  return (
    <Routes>
      <Route path="/app/sign-in" element={<SignInPage />} />
      <Route path="*" element={<Navigate to="/app/sign-in" replace />} />
    </Routes>
  )
}
