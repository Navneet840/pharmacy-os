import { initializeApp, getApps, type FirebaseApp } from 'firebase/app';
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  signOut,
  setPersistence,
  browserLocalPersistence,
  type Auth,
} from 'firebase/auth';
import {
  initializeFirestore,
  getFirestore,
  persistentLocalCache,
  persistentMultipleTabManager,
  type Firestore,
} from 'firebase/firestore';
import { initializeAppCheck, ReCaptchaV3Provider } from 'firebase/app-check';

const RUNTIME_CONFIG_STORAGE_KEY = 'pharmacyos_web_fb_cfg_v1';
const LOCKED_PROJECT_ID = 'pharmacyos-7955d';
const LOCKED_SENDER_ID = '905709651658';

interface SavedWebConfig {
  apiKey: string;
  appId: string;
}

export function validateFirebaseWebPair(
  apiKeyRaw: string,
  appIdRaw: string,
): SavedWebConfig | null {
  const apiKey = apiKeyRaw.trim();
  const appId = appIdRaw.trim();
  if (!/^AIza[0-9A-Za-z_-]{20,}$/.test(apiKey)) return null;
  if (!new RegExp(`^1:${LOCKED_SENDER_ID}:web:[0-9A-Za-z]+$`).test(appId)) return null;
  return { apiKey, appId };
}

export function parseFirebaseConfigSnippet(raw: string): {
  config: SavedWebConfig | null;
  error?: string;
} {
  const projectMatch = raw.match(/projectId\s*[:=]\s*["']([^"']+)["']/i);
  if (projectMatch && projectMatch[1].trim() !== LOCKED_PROJECT_ID) {
    return {
      config: null,
      error: `Wrong Firebase project (${projectMatch[1]}). Please select project "${LOCKED_PROJECT_ID}".`,
    };
  }
  const keyMatch = raw.match(/AIza[0-9A-Za-z_-]{20,}/);
  const appMatch = raw.match(new RegExp(`1:${LOCKED_SENDER_ID}:web:[0-9A-Za-z]+`));
  if (!keyMatch || !appMatch) {
    return {
      config: null,
      error: `Could not find a valid Web apiKey and appId for project "${LOCKED_PROJECT_ID}".`,
    };
  }
  const validated = validateFirebaseWebPair(keyMatch[0], appMatch[0]);
  if (!validated) {
    return { config: null, error: 'Invalid Firebase Web key or App ID format.' };
  }
  return { config: validated };
}

function readSavedWebConfig(): SavedWebConfig | null {
  if (typeof window === 'undefined') return null;
  try {
    const raw = window.localStorage.getItem(RUNTIME_CONFIG_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<SavedWebConfig>;
    return validateFirebaseWebPair(parsed.apiKey || '', parsed.appId || '');
  } catch {
    return null;
  }
}

export function saveRuntimeWebConfig(apiKey: string, appId: string): boolean {
  const valid = validateFirebaseWebPair(apiKey, appId);
  if (!valid || typeof window === 'undefined') return false;
  window.localStorage.setItem(RUNTIME_CONFIG_STORAGE_KEY, JSON.stringify(valid));
  return true;
}

const runtimeSaved = readSavedWebConfig();

export const NAMED_DATABASE_ID =
  import.meta.env.VITE_FIREBASE_DATABASE_ID ||
  'ai-studio-android-pharmacy-6ec00167-252e-4594-9ae5-6311726a623c';

function cleanEnvVal(v: string | undefined): string {
  return (v || '').trim().replace(/^["',]+|["',]+$/g, '').trim();
}

const envApiKey = cleanEnvVal(import.meta.env.VITE_FIREBASE_API_KEY);
const envAppId = cleanEnvVal(import.meta.env.VITE_FIREBASE_APP_ID);

export const buildEnvStatus = {
  hasApiKey: Boolean(envApiKey),
  hasAppId: Boolean(envAppId),
};

const firebaseConfig = {
  apiKey: envApiKey || runtimeSaved?.apiKey || '',
  authDomain: (
    import.meta.env.VITE_FIREBASE_AUTH_DOMAIN || 'pharmacyos-7955d.firebaseapp.com'
  ).trim(),
  projectId: (import.meta.env.VITE_FIREBASE_PROJECT_ID || LOCKED_PROJECT_ID).trim(),
  storageBucket: (
    import.meta.env.VITE_FIREBASE_STORAGE_BUCKET || 'pharmacyos-7955d.firebasestorage.app'
  ).trim(),
  messagingSenderId: (
    import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID || LOCKED_SENDER_ID
  ).trim(),
  appId: envAppId || runtimeSaved?.appId || '',
};

export const isFirebaseConfigured = Boolean(
  firebaseConfig.apiKey &&
    firebaseConfig.projectId &&
    firebaseConfig.appId &&
    !firebaseConfig.apiKey.includes('YOUR_'),
);

let appInstance: FirebaseApp | null = null;
let authInstance: Auth | null = null;
let dbInstance: Firestore | null = null;

if (isFirebaseConfigured) {
  appInstance = getApps().length > 0 ? getApps()[0] : initializeApp(firebaseConfig);
  const appCheckSiteKey = cleanEnvVal(import.meta.env.VITE_FIREBASE_APPCHECK_SITE_KEY);
  if (appCheckSiteKey && typeof window !== 'undefined') {
    const debugToken = cleanEnvVal(import.meta.env.VITE_FIREBASE_APPCHECK_DEBUG_TOKEN);
    if (debugToken) {
      (self as unknown as Record<string, unknown>).FIREBASE_APPCHECK_DEBUG_TOKEN =
        debugToken === 'true' ? true : debugToken;
    }
    try {
      initializeAppCheck(appInstance, {
        provider: new ReCaptchaV3Provider(appCheckSiteKey),
        isTokenAutoRefreshEnabled: true,
      });
    } catch {
      // Keep Monitor-mode rollouts non-blocking if App Check is blocked by browser extensions
    }
  }
  authInstance = getAuth(appInstance);
  setPersistence(authInstance, browserLocalPersistence).catch(() => {
    // Fallback silently to default persistence if restricted by browser privacy mode
  });
  try {
    dbInstance = initializeFirestore(
      appInstance,
      {
        localCache: persistentLocalCache({
          tabManager: persistentMultipleTabManager(),
        }),
      },
      NAMED_DATABASE_ID,
    );
  } catch {
    dbInstance = getFirestore(appInstance, NAMED_DATABASE_ID);
  }
}

export const firebaseApp = appInstance;
export const auth = authInstance;
export const db = dbInstance;

export async function signInWithGoogleSecure(): Promise<void> {
  if (!auth) {
    throw new Error('Firebase Web configuration is missing. Add web/.env first.');
  }
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({
    prompt: 'select_account',
  });
  try {
    await signInWithPopup(auth, provider);
  } catch (err: unknown) {
    const code = (err as { code?: string })?.code || '';
    if (code === 'auth/popup-blocked' || code === 'auth/operation-not-supported-in-this-environment') {
      await signInWithRedirect(auth, provider);
      return;
    }
    throw err;
  }
}

export async function completeRedirectSignInIfNeeded(): Promise<void> {
  if (!auth) return;
  try {
    await getRedirectResult(auth);
  } catch {
    // Handled gracefully by auth state listener or manual retry
  }
}

export async function signOutCleanly(): Promise<void> {
  if (!auth) return;
  await signOut(auth);
}
