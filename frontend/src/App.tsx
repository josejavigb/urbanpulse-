import { createBrowserRouter, RouterProvider } from 'react-router'
import { routes } from './app/routes'
import { SessionProvider } from './session/SessionProvider'

const router = createBrowserRouter(routes)

export default function App() {
  return (
    <SessionProvider>
      <RouterProvider router={router} />
    </SessionProvider>
  )
}
