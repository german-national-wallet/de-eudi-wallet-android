### Release Notes - v0.85.0 (1286)

**Note:** All previous wallet data will be deleted when upgrading to this version.

**Features**

- New dashboard design
  - new teaser cards for adding the PID and other credentials
  - replace "add credential" screen with credential catalogue
- Opening the activity tab now requires device authentication.
- Activity log entries are now encrypted before they are stored.
- The Settings page now includes links to: Support/FAQ, About and Imprint, Privacy Policy and Terms and Conditions, all localized in DE or EN based on device settings.
- The wallet now enforces CRL revocation checks (with hard fail).
- Presentations are now refused when the relying party's registration certificate can't be validated.
- The d-you icon is now used as the status bar notification icon.

**Fixes**

- Fixed an issue causing errors when the issuer required a presentation during the authorization-code flow.
