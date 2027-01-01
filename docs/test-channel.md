# Separate TEST channel

The stable install and release feed are untouched. TEST 2 uses
`com.armageddon.yonetici.test`, version code 11, and a dedicated signing key.
Earlier ephemeral previews cannot be upgraded in place to this package.
Do not uninstall the stable/old preview or delete their vaults.

The validation workflow produces an **unsigned** release for inspection. The
publishing workflow triggers only on explicitly created `test-<code>-<version>`
tags, requires a separately provisioned TEST key, validates the signer/package
and strictly increasing version code, and creates a GitHub prerelease, never a
stable/latest release. Public prereleases are publicly downloadable; obtain
owner approval before making that publication. No production signing secret is
used. Set repository Actions secrets TEST_KEYSTORE_B64, TEST_STORE_PASSWORD,
TEST_KEY_ALIAS, TEST_KEY_PASSWORD, and repository Actions variable
TEST_CERT_SHA256 (the new TEST certificate's SHA-256). Keep the encrypted
keystore and password in owner-controlled secure backup; never commit them,
print values or put them into APKs.
 
A manual check/daily check uses public GitHub prerelease metadata only. It
selects the highest valid code, requires a SHA-256 digest and exact expected
asset URL, and verifies package, installed certificate, version code and name
before launching Android's normal confirmation screen. Test update progression
with successive test codes on a disposable device, preserving settings/vault,
and check stable/latest is unchanged before/after.


### Explicit TEST publish branch
For each new version, update `docs/test-release.json`, the matching Gradle TEST defaults, and the bundled release history. After CI succeeds on an integration commit, create a new branch named `publish-test/test-<code>-<version>` at that exact commit. This is an explicit TEST release trigger, not an integration branch. The same dedicated signing workflow validates version monotonicity, runs tests, verifies the APK and the pinned TEST certificate, then uses the repository workflow token to create a same-commit tag and a prerelease only. It never updates the stable channel and never overwrites an existing tag. No long-lived local token is required. The original test-tag trigger is still available.
