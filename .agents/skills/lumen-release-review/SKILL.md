---
name: lumen-release-review
description: Review Lumen contributions, release candidates, security boundaries and public distribution readiness. Use before publishing changes, creating release artifacts, broadening device support or reviewing permission and migration changes.
---

# Public release review

Read [contributing](../../../CONTRIBUTING.md), [security](../../../SECURITY.md), [privacy](../../../docs/privacy.md), [installation](../../../docs/installation.md) and [third-party notices](../../../THIRD_PARTY_NOTICES.md).

1. Check the intended branch, commit and scope. Inspect staged changes and relevant history (not just the working tree) for device addresses/IDs, migration snapshots, private images, logs, credentials, contact data and signing material. Review what is actually distributed in built APKs and release attachments. Don't print secrets you find.
2. Verify app permissions, manifest, Home redirect allowlist and recovery handling. Do not broaden accessibility events, window inspection or key capture to work around firmware differences; require negative tests for unauthorized events/targets and failed recovery paths when changing those boundaries.
3. Verify dependency and asset provenance, attribution and licenses. Don't publish personal wallpaper packs or provider media. Don't claim third-party endorsement or universal TV compatibility.
4. Apply [lumen-build-test](../lumen-build-test/SKILL.md) to the candidate. Verify package identity and build provenance. Treat debug APKs as debug artifacts and unsigned optimized APKs as unsigned. No official signed release exists in the initial publication; use only explicitly approved signing/release arrangements.
5. Check documentation against implemented behavior, including recovery, signing continuity, opt-in artwork and limitations. For compatibility claims, distinguish host tests, instrumentation execution and actual physical device checks.
6. Summarize blockers and remaining risks before publishing. Use the normal PR and CI checks; don't relax protections or publish private history, a new release, or change repository visibility without authorization relevant to that operation. Report vulnerabilities through the private process in SECURITY.md rather than public issues containing sensitive details.

Passing automated checks alone does not establish that a release is safe on every TV.
