import { lazy, Suspense, type ReactNode } from 'react';
import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import Auth from './pages/Auth';
import Landing from './pages/Landing';
import { getAccessToken } from './services/authSession';
import { USE_MOCKS } from './services/api';

const Workspace = lazy(() => import('./Workspace'));
const FindBlood = lazy(() => import('./pages/FindBlood'));
const AccountRecovery = lazy(() => import('./pages/AccountLifecycle').then(module => ({ default: module.AccountRecovery })));
const RequestBloodAssistance = lazy(() => import('./pages/BloodAssistance').then(module => ({ default: module.RequestBloodAssistance })));
const TrackBloodAssistance = lazy(() => import('./pages/BloodAssistance').then(module => ({ default: module.TrackBloodAssistance })));

function WorkspaceRoute() {
  if (!USE_MOCKS && !getAccessToken()) return <Navigate to="/login" replace />;
  return <Workspace />;
}

function ParticipantPage({children}: {children: ReactNode}) {
  const location = useLocation();
  if (import.meta.env?.MODE === 'pilot' && !getAccessToken()) {
    return <Navigate to="/login" replace state={{participantPath: location.pathname}} />;
  }
  return <>{children}</>;
}

export default function App(){return <Suspense fallback={<p role="status">Loading page…</p>}><Routes>
  <Route path="/" element={<Landing/>}/>
  <Route path="/find-blood" element={<ParticipantPage><FindBlood/></ParticipantPage>}/>
  <Route path="/blood-assistance" element={<ParticipantPage><RequestBloodAssistance/></ParticipantPage>}/>
  <Route path="/blood-assistance/track" element={<ParticipantPage><TrackBloodAssistance/></ParticipantPage>}/>
  <Route path="/login" element={<Auth mode="login"/>}/>
  <Route path="/register" element={<Auth mode="register"/>}/>
  <Route path="/recover-account" element={<AccountRecovery/>}/>
  <Route path="/app/*" element={<WorkspaceRoute/>}/>
</Routes></Suspense>}
