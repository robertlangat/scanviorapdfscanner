# Play Console answers: Data safety, ads, content rating, permissions

These answers match the code in this repository (on-device processing + Google Mobile Ads SDK 24.8 + UMP).
Re-check them if you add cloud sync, analytics or another SDK.

## Data safety
**Does your app collect or share any of the required user data types?** Yes (because of AdMob).
**Is all of the user data collected by your app encrypted in transit?** Yes.
**Do you provide a way for users to request that their data is deleted?** Documents never leave the device; users delete them in the app. For ad data, users reset/delete the advertising ID in Android settings. Answer: "No" to account-based deletion (no accounts), and describe this in the privacy policy.

| Data type | Collected | Shared | Optional? | Purposes |
|---|---|---|---|---|
| Location › Approximate location (derived from IP by AdMob) | Yes | Yes | Required | Advertising or marketing, Analytics, Fraud prevention/security |
| App activity › App interactions (ad views/clicks) | Yes | Yes | Required | Advertising or marketing, Analytics, Fraud prevention/security |
| App info and performance › Crash logs, Diagnostics (SDK) | Yes | Yes | Required | Analytics, Fraud prevention/security |
| Device or other IDs › Advertising ID / device IDs | Yes | Yes | Required | Advertising or marketing, Analytics, Fraud prevention/security |

**Not collected:** Photos, files and docs (scans, imported images/PDFs and recognized text are processed only on the device; on-device processing is not "collection" under Play's definition), personal info, contacts, financial info, messages, audio.
Google's guidance for the Mobile Ads SDK: https://developers.google.com/admob/android/privacy/play-data-disclosure

## Ads
**Does your app contain ads?** Yes.
**Advertising ID:** Yes, the app uses the advertising ID, purpose: Advertising or marketing (permission `com.google.android.gms.permission.AD_ID` is added by the SDK).

## App access
All functionality is available without special access (no login).

## Target audience and content
Target age groups: **18 and over** (or 13+ if you prefer). Do **not** select under-13 groups: the app isn't designed for children, and doing so would require Families-certified ad settings.
Appeal to children: No.

## Content rating questionnaire (IARC)
Category: **Utility, Productivity, Communication or Other**. Answer "No" to violence, sexuality, language, controlled substances, gambling. User interaction / sharing content with other users: No (sharing is via the user's own apps). Shares location: No. Digital purchases: No. Expected rating: Everyone / PEGI 3.

## Permissions
- `CAMERA`: scanning documents. Used only while the scan screen is open.
- `INTERNET`, `ACCESS_NETWORK_STATE`, `AD_ID`: ads.
No sensitive permissions (no storage, location or contacts permissions; files are accessed through the system pickers).

## Government apps, financial features, health
Not applicable: answer No.
