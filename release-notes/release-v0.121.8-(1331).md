### Release Notes - v0.121.8 (1331)

**Features**

- The remaining number of PIN entry attempts is now displayed after an incorrect entry.
- Improved error handling and user facing error messages for potential backend errors.
- An authorized-code flow request now opens in an in-app brower tab.
- Added a 'Report to DPA' (Data Protection Authority) feature during presentation.
- PIN session token and revocation code are now encrypted in both directions.
- Updated and improved the explanatory text throughout the onboarding screens.
- Improved UX and added an 'Open in browser' fallback when the in-app support form fails to load.
- View the relying party's service details from the request screen.


**Fixes**

- Credentials of docType/vct PID can only be issued by certified PID provider for Germany.
- Improved error handling for an expired response URI, and honor the redirect_uri provided.
- Fixed an issue that prevented mDL issuance from succesfully completing.
- Fixed errors occuring during Transport PIN / CAN entry.
- Improved error handling during request timeouts.
