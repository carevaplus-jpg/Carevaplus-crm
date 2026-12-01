import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import '@fontsource-variable/inter/opsz.css'
import './index.css'
import App from './App.tsx'
import { setupServiceWorker } from './lib/pwa'
import { setupNativeShell } from './lib/native'
import { applyMotionLevel, usePrefs } from './store/prefs'

setupServiceWorker()
setupNativeShell()
// Follow the motion choice from Personalize before the first frame.
applyMotionLevel(usePrefs.getState().motion)

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
