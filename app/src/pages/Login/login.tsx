import { useContext, useState } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';
import { GoogleAuthProvider, signInWithPopup } from 'firebase/auth';
import { auth } from '../../config/firebase';
import AuthContext from '../../context/authContext';

export default function Login() {
  const ctx = useContext(AuthContext);
  const navigate = useNavigate();
  const [error, setError] = useState<string | null>(null);

  // Without Firebase (local mode) or once signed in, go straight to the wizard.
  if (!ctx?.authEnabled || ctx.user) return <Navigate to="/ied" replace />;

  const handleGoogleLogin = async () => {
    if (!auth) return;
    try {
      await signInWithPopup(auth, new GoogleAuthProvider());
      navigate('/ied');
    } catch (e) {
      console.error(e);
      setError('Sign-in failed. Close any blocked pop-up and try again.');
    }
  };

  return (
    <main className="grid min-h-screen place-items-center px-4">
      <div className="w-full max-w-sm">
        <div className="plate px-6 py-6">
          <span className="eng block text-[34px] font-bold leading-none tracking-[0.14em]">ERENO 2.0</span>
          <span className="eng mt-2 block text-[12px] font-medium tracking-[0.16em] text-engrave-dim">
            IEC 61850 GOOSE · SV dataset generator
          </span>
        </div>
        <div className="rounded-b-[3px] border border-t-0 border-line bg-sheet px-6 py-6">
          <p className="text-[15px] text-ink-2">Sign in to configure datasets, follow your runs and keep presets.</p>
          <button type="button" onClick={handleGoogleLogin} className="btn btn-primary mt-5 w-full min-h-10">
            Sign in with Google
          </button>
          {error && <p role="alert" className="mt-3 text-sm font-medium text-attack-deep">{error}</p>}
        </div>
      </div>
    </main>
  );
}
