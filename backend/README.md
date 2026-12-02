# Scanviora cloud backend (proposal + scaffold)

> **Status: scaffold, not deployed, not tested.** The Android app ships with cloud features
> disabled until `SCANVIORA_CLOUD_API_BASE_URL` / `SCANVIORA_CLOUD_ANON_KEY` are set.

## Recommended stack: Supabase

- **Auth**: Supabase Auth (email magic link + Google sign-in). Accounts are only needed for cloud features.
- **Database**: Postgres with row-level security on every table (`owner_id = auth.uid()`), see `supabase/migrations/0001_init.sql`.
- **Files**: private `scans` storage bucket; objects under `<owner_id>/…`, protected by a storage RLS policy.
- **Edge Functions**: `share` (protected links: password, expiry, revocation enforced server-side). Planned: `fax` (provider adapter), `account-delete`.
- **Portal**: a responsive web app (e.g. Next.js or SvelteKit on Vercel) using the same Supabase project with the user's JWT, so RLS applies to every request. Not built yet.

### Sync design
- Each document/page row carries `revision`. Clients send the revision they edited from; the trigger rejects stale writes (`40001`).
- On a stale write the client fetches the server copy, merges non-overlapping fields (title, tags, favorite, page order), and if page content/edits both changed, uploads its version to `conflicts` and creates a "(conflict copy)" document — **both versions are preserved**.
- Deletes are tombstones (`deleted_at`) so offline devices learn about them; a nightly job purges tombstones and storage objects after 30 days.
- Uploads are resumable (TUS via Supabase Storage) and queued in a WorkManager job with network constraints, so interrupted uploads resume.
- Locked (password-protected) documents are uploaded only as ciphertext, or not at all (user's choice).

### Account & data deletion
`account-delete` function: deletes storage objects under the user's prefix, then `auth.admin.deleteUser` (rows cascade).

## Setup
1. `npm i -g supabase` then `supabase init` / `supabase link --project-ref <ref>` inside `backend/`.
2. `supabase db push` to apply migrations.
3. `supabase functions deploy share` and set secrets: `supabase secrets set SCANVIORA_PORTAL_URL=https://your-portal`.
4. In the Android project's `local.properties` (git-ignored):
   ```
   SCANVIORA_CLOUD_API_BASE_URL=https://<ref>.supabase.co
   SCANVIORA_CLOUD_ANON_KEY=<anon public key>
   ```
   The **service role key and fax provider keys stay on the backend only.**

## Fax (optional, last)
Use a legitimate API provider (e.g. Sinch Fax/Phaxio, Documo mFax, or Telnyx Programmable Fax). A `fax` edge function should:
quote the fee → app shows destination number + fee for explicit confirmation → submit → store the provider job id →
receive the provider's delivery webhook → app shows status. Then set `SCANVIORA_FAX_ENABLED=true`.

## Required tests before going live
Two-client sync, offline edit recovery, cross-account access denial (direct REST + storage URL guessing),
expired/revoked/password links, account deletion. None of these have been run yet.
