### Release v0.103.0 (1304)

**Features**

- Added improved error dialogs which now include sections with the Trace ID and the ability to copy the last 5 minutes worth of logs for submitting a diagnostic report, if the user chooses.
- Improved the explanatory text on all screens, both the original German and localized English.
- Improved the credential presentation and inspection screens, which now include issuer data as provided in the Registration certificate.
- Added new loading and transition screens, and improved existing ones.
- The Accessibility Statement is now linked from the Settings menu.
- Added a confirmation dialog before deleting a credential.
- Updated "?" buttons on numerous screens to open relevant help pages in the in-app browser.
- A verified Android App Link is now used as the authorization-code flow redirect URL.

**Fixes**

- Fixed an issue with NFC antenna usage, and the onboarding animations now show the correct position based on the device.
- Fixed an issue where the NFC animations incorrectly played on a loop.
- A second presentation request would always fail if the app was kept open in the background following an initial presentation.
- Selecting 'I don't have either of these IDs' during onboarding incorrectly returned the user to the home screen.
- In multiple credential presentations, the Show Details button incorrectly expanded all cards.
- The app would crash if the device was kept unlocked for longer than 4 hours.
- Fixed an issue that prevented Android devices with an expired, but not explicitly revoked, certificate from installing the app.
- Fixed an issue where key attestations were fetched from the EU reference wallet during EAA issuance. The wallet does not support key attestations for EAAs.
- The wallet correctly locks after account revocation.
- Fixed an issue with incorrect handling of cold-start deep links.