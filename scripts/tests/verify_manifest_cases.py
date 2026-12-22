"""Host-only regression checks for the owner-approved Home redirect manifest contract."""
from copy import deepcopy
from pathlib import Path
import unittest
from xml.etree import ElementTree

from verify_manifest import (
    ACCESSIBILITY_PERMISSION,
    ANDROID,
    REDIRECT_SERVICE,
    REDIRECT_XML,
    verify,
    verify_redirect_policy,
)

SOURCE = Path(__file__).resolve().parents[2] / "app/src/main/AndroidManifest.xml"


class RedirectManifestTests(unittest.TestCase):
    def setUp(self):
        self.manifest = ElementTree.parse(SOURCE).getroot()
        self.policy = ElementTree.parse(REDIRECT_XML).getroot()
        self.service = self.manifest.find("application/service")

    def test_source_and_merger_qualified_name(self):
        self.assertEqual([], verify(self.manifest, True))
        self.service.set(ANDROID + "name", REDIRECT_SERVICE)
        self.manifest.set("package", "app.lumen.tv")
        self.assertEqual([], verify(self.manifest, False))

    def test_source_permission_contract_requires_explicit_review(self):
        # No ambient/collections feature requires notification, storage or
        # privileged settings access. A future consented capability must
        # intentionally update this policy rather than expand it silently.
        for tag in ("uses-permission", "uses-permission-sdk-23"):
            for permission in ("android.permission.READ_MEDIA_IMAGES",
                               "android.permission.WRITE_SECURE_SETTINGS",
                               "android.permission.QUERY_ALL_PACKAGES"):
                with self.subTest(tag=tag, permission=permission):
                    manifest = deepcopy(self.manifest)
                    ElementTree.SubElement(manifest, tag, {ANDROID + "name": permission})
                    self.assertTrue(verify(manifest, True))

    def test_source_extra_exported_components_require_explicit_review(self):
        for kind in ("activity", "activity-alias", "service", "receiver", "provider"):
            with self.subTest(kind=kind):
                manifest = deepcopy(self.manifest)
                ElementTree.SubElement(manifest.find("application"), kind, {
                    ANDROID + "name": ".UnexpectedEntryPoint",
                    ANDROID + "exported": "true",
                })
                self.assertTrue(verify(manifest, True))

    def test_application_privacy_flags_cannot_be_weakened_or_omitted(self):
        for source_only in (True, False):
            for name in ("allowBackup", "usesCleartextTraffic"):
                for value in ("true", None):
                    with self.subTest(source_only=source_only, name=name, value=value):
                        manifest = deepcopy(self.manifest)
                        manifest.set("package", "app.lumen.tv")
                        application = manifest.find("application")
                        if value is None:
                            application.attrib.pop(ANDROID + name)
                        else:
                            application.set(ANDROID + name, value)
                        self.assertIn("Application android:" + name + " must explicitly be false",
                                      verify(manifest, source_only))

    def test_application_declaration_is_required(self):
        for source_only in (True, False):
            with self.subTest(source_only=source_only):
                manifest = deepcopy(self.manifest)
                manifest.set("package", "app.lumen.tv")
                manifest.remove(manifest.find("application"))
                self.assertIn("Exactly one application declaration is required",
                              verify(manifest, source_only))

    def test_other_accessibility_service_rejected(self):
        duplicate = deepcopy(self.service)
        duplicate.set(ANDROID + "name", ".UnapprovedService")
        self.manifest.find("application").append(duplicate)
        self.assertTrue(verify(self.manifest, True))

    def test_permission_and_event_filter_cannot_be_weakened(self):
        self.service.set(ANDROID + "permission", "unrelated.permission")
        self.assertTrue(verify(self.manifest, True))
        self.service.set(ANDROID + "permission", ACCESSIBILITY_PERMISSION)
        ElementTree.SubElement(self.service.find("intent-filter"), "action", {
            ANDROID + "name": "android.intent.action.VIEW"})
        self.assertTrue(verify(self.manifest, True))

    def test_policy_rejects_broader_packages_events_and_capabilities(self):
        self.assertEqual([], verify_redirect_policy(self.policy))
        for attr, value in (
            ("packageNames", "com.google.android.apps.tv.launcherx,other.app"),
            ("accessibilityEventTypes", "typeAllMask"),
            ("canRetrieveWindowContent", "true"),
            ("accessibilityFlags", "flagRequestFilterKeyEvents"),
            ("canPerformGestures", "true"),
        ):
            with self.subTest(attr=attr):
                widened = deepcopy(self.policy)
                widened.set(ANDROID + attr, value)
                self.assertTrue(verify_redirect_policy(widened))


if __name__ == "__main__":
    unittest.main()
