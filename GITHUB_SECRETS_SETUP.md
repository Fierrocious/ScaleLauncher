# GitHub Actions signing secrets

The release workflow in this project now uses **four** GitHub repository secrets.
It expects the new PKCS12 release keystore and does not use the previous signing
secret values or a separate `KEYSTORE_TYPE` secret.

## Required repository secrets

Open your GitHub repository, then go to:

**Settings → Secrets and variables → Actions → Repository secrets**

For each name below, create or update the secret with the corresponding value
from your **new** release keystore:

| Secret name | Value |
|---|---|
| `KEYSTORE_BASE64` | Base64-encoded contents of the new `.keystore` / `.p12` file |
| `KEYSTORE_PASSWORD` | New keystore password |
| `KEY_PASSWORD` | New private-key password |
| `KEY_ALIAS` | `scalelauncher` (if that is the alias in your new keystore) |

The workflow fixes the keystore type to `PKCS12`, so `KEYSTORE_TYPE` is not
required. You may delete the old `KEYSTORE_TYPE` repository secret.

## Replace the old values safely

1. Back up the new keystore file in at least two secure locations.
2. In **Settings → Secrets and variables → Actions**, edit each of the four
   existing secrets and replace its value with the matching value from the new
   keystore. If a secret does not exist, choose **New repository secret**.
3. Delete any obsolete signing secrets that are not used by the workflow,
   including `KEYSTORE_TYPE` if you previously created it.
4. Do not upload the keystore, password file, or secret values to the repository.
5. Run the workflow from **Actions → Build APK → Run workflow**.
6. Confirm that the keystore validation and APK signature verification steps
   succeed before publishing the release.

GitHub does not let a workflow read back an existing secret value. Therefore,
you cannot verify which key is stored by viewing the secret in GitHub. The
workflow validates the supplied keystore during the build.

## Important

The new signing certificate is different from the old signing certificate.
An APK signed with the new key will generally not install as an update over an
APK signed with the old key. Keep the new keystore permanently and do not lose
it; future updates must use the same new signing key.
