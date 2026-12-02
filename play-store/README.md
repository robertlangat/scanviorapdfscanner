# Publishing Scanviora on Google Play

Everything in the app is ready for a Play upload: it targets **Android 16 (API 36)** as Play now requires, passes the **16 KB page-size** check, builds a minified release **App Bundle**, and includes **AdMob** with Google's consent form (UMP). What's left are the steps only the account owner can do.

## 1. Fill in the last blank (2 min)
In `docs/privacy-policy.html` replace both `SUPPORT_EMAIL` with your support email, commit and push.

## 2. Host the privacy policy (1 min)
GitHub repo → **Settings → Pages** → Source: *Deploy from a branch* → Branch `feature/scanviora-offline-mvp` (or `main` once merged), folder **/docs** → Save.
It will be live at https://robertlangat.github.io/scanviorapdfscanner/privacy-policy.html (the app's Settings screen links there).

## 3. Create your upload key and let CI sign the bundle
On your computer (keep the `.jks` file and passwords somewhere safe, never in Git):
```bash
keytool -genkeypair -v -keystore scanviora-upload.jks -alias scanviora -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 scanviora-upload.jks > keystore.b64      # macOS: base64 -i scanviora-upload.jks > keystore.b64
```
GitHub repo → **Settings → Secrets and variables → Actions → New repository secret**, add:
`SCANVIORA_KEYSTORE_BASE64` (contents of keystore.b64), `SCANVIORA_KEYSTORE_PASSWORD`, `SCANVIORA_KEY_ALIAS` (`scanviora`), `SCANVIORA_KEY_PASSWORD`.
The next push produces a **signed** `app-release.aab` in the workflow run's Artifacts (`scanviora-release-aab`). The versionCode is the CI run number, so every build can be uploaded.
(Or build locally: create `keystore.properties` as described in the main README and run `./gradlew bundleRelease`.)

## 4. AdMob setup
- In AdMob, the app's ad units are already wired: banner `…/9413119765` (library screen), interstitial `…/4543724438` (after finishing an export, max once per 3 min). Debug builds use Google's test ads, so tapping ads while testing is safe. **Never tap live ads in a release build.**
- AdMob → **Privacy & messaging**: create and publish a **GDPR** message (and **US states** message) for this app. The app already shows them through UMP; without a published message, users in the EEA/UK get no ads.
- **app-ads.txt**: put this line at the root of the website you list as "Developer website" in Play (e.g. `https://yourdomain.com/app-ads.txt`):
  ```
  google.com, pub-8306955081407788, DIRECT, f08c47fec0942fa0
  ```
- After the app is live, link it to the Play listing in AdMob (Apps → App settings → Add store listing).

## 5. Play Console
1. **Create app**: name *Scanviora – PDF Scanner*, default language English, App, Free.
2. **Store listing**: text from `listing.md`; graphics from `graphics/` (icon 512×512, feature graphic 1024×500). Add **at least 2 phone screenshots**. Take them on your phone: home with a few scans, crop screen, viewer, export screen.
3. **App content**: answer using `data-safety.md` (privacy policy URL, ads = Yes, advertising ID = Yes, Data safety table, target audience 18+, content rating questionnaire, app access = no login).
4. **Testing**: upload the signed `.aab` to **Internal testing** first and install it from Play on your phone.
   If your developer account is a **personal** account created after Nov 2023, Google requires a **closed test with at least 12 testers opted in for 14 continuous days** before you can apply for production. Check the Dashboard in Play Console for the exact requirement on your account.
5. **Production**: create a release with the same `.aab` and roll out.

## Checklist status
| Item | Status |
|---|---|
| Target API 36, compile SDK 36 | Done |
| 16 KB native library alignment | Done (checked in CI by `scripts/check_16kb.py`) |
| Release App Bundle with R8 | Done (unsigned until you add the signing secrets) |
| AdMob banner + interstitial, test ads in debug | Done |
| Consent (GDPR/US states) via UMP, "Ad privacy choices" in Settings | Done in app; publish messages in AdMob |
| Privacy policy | Written; needs your email + GitHub Pages switched on |
| Listing text, icon, feature graphic | Done (`listing.md`, `graphics/`) |
| Phone screenshots | You take them |
| Data safety / content rating / ads answers | Prepared in `data-safety.md` |
| app-ads.txt | Needs your developer website |
