/// <reference types="vite/client" />

// Build-time settings of the admin app (../Doc/deployment.html). Each is optional.
interface ImportMetaEnv {
  /** The backend's origin, e.g. https://api.example.lk (ADMA-01); http://localhost:8080 when not set. */
  readonly VITE_API_URL?: string;
  /** Mailpit's inbox, shown after an e-mail is sent on a local backend; http://localhost:8025 when not set. */
  readonly VITE_MAILPIT_URL?: string;
  /** Where error reports go (OBS-01): a Sentry or GlitchTip DSN. Empty: no reporting. */
  readonly VITE_SENTRY_DSN?: string;
  /** The environment error reports name, e.g. staging; the Vite mode when not set. */
  readonly VITE_SENTRY_ENVIRONMENT?: string;
  /** The release error reports name, e.g. 1.4.0+abc1234. */
  readonly VITE_RELEASE?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
