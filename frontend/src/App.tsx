import { createBrowserRouter, RouterProvider } from 'react-router'
import { routes } from './app/routes'
import { SessionProvider } from './session/SessionProvider'
import { ThemeProvider } from './ui/ThemeProvider'

const router = createBrowserRouter(routes)

export default function App() {
  return (
    <ThemeProvider>
      <SessionProvider>
        <RouterProvider router={router} />
      </SessionProvider>
    </ThemeProvider>
  )
}
