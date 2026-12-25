# Security policy

## Reporting a vulnerability

Please do not publish exploit details, signing credentials, passwords, private keys, or personal data in a public issue. Contact the project maintainer privately through the contact method listed on the GitHub profile/repository.

## Signing-key handling

- Never commit a release keystore, Base64 keystore value, signing password, or signing properties file.
- Store `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, and `KEY_ALIAS` as GitHub Actions repository secrets.
- Restrict who can edit repository Actions workflows and access repository settings.
- Keep an encrypted offline backup of the release keystore and its passwords in separate secure locations.
- If a signing key is exposed, treat it as compromised. Android app signing keys generally cannot be rotated transparently for users who already installed an app signed by the old key.
