-- Two-step sign-in with an authenticator app (AUTN-08, security.html#authn). Expand only.
alter table app_user
    -- The TOTP secret, encrypted with AES-GCM under MFA_ENCRYPTION_KEY and bound to the user's id
    -- (TwoStepSecrets): set when setup starts, kept once two-step sign-in is on. Never in plain text.
    add column mfa_secret bytea,
    -- The last 30-second step whose code was accepted, so a code can't be used twice.
    add column mfa_last_step bigint,
    -- SHA-256 of each unused recovery code (hex); a code is removed when it's used.
    add column mfa_recovery_codes text[];
