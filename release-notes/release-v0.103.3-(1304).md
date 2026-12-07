### Release Notes - v0.103.3 (1304)

**Features**

- Update final localization strings from Figma tokens
- Confirm before deleting a credential on the detail screen
- Offer support and a diagnostic report on error dialogs
- Register push notifications by time of registration
- Pre-final localization text tokens
- Read the eID provider's attributes and certificate from the SDK
- Redesign the PID and EAA details screens
- Redesign the data details screens
- Show update screen on MDVM OUTDATED_APP_VERSION
- Link the help buttons to the d-you support pages
- Redesign credential presentation
- Add accessibility statement url to settings
- Redirect auth-code issuance through a verified App Link
- Replace onboarding videos with Lottie animations
- Replace the app loader with the breathing loading ring
- Show provider data from the issuer registration certificate
- Animate the round checkbox with a radial wash and check scale-in
- Show issuer row on the document detail screen
- Remove the privacy policy from the issuer details screen

**Fixes**

- Strip debug components from non-dev release builds
- Expand "Show details" per credential card on the reques…
- Show the shared documents after a PID batch refresh
- Stop the first presentation from closing the second one's scope
- Implement back navigation handling on dashboard
- NFC antenna position fixes
- Remove success screen after qr presentation
- Crash! update presentation scope management to ensure closure
- Show the locked Digital ID artwork from Figma
- Show the no ID card notice instead of leaving the issuance
- Keep PID issuance on the eID flow after switching the PID provider
- Ask for the device credential instead of crashing when the storage is locked
- Lock the wallet when RWSCA or WPB returns ACCOUNT_REVOKED
- Stop fetching EAA key attestations from the reference wallet provider
- Reject cold-start deep links and remove the internal eudi-wallet:// scheme
- Align request screen loading text and claim sheet paddi…
- Recover from KEY_ALREADY_REGISTERED during wallet registration
- Recover from MDVM ACCOUNT_NOT_FOUND during wallet registration

**Other changes**

- Update terms of use and privacy notice to final URLs
- Hardcode PID Credential Configuration v3, remove fallback IDs and rem…
- Bump shared-ci to v2.5.2
- Adds Release Notes for v0.85.0-(1286)
- Accept feature flags without strategies or value
- Lower MDVM token renewal buffer to 2.5 minutes
