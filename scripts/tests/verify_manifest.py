"""Verify the launcher contract in an Android manifest."""

import argparse
import sys
from pathlib import Path
from xml.etree import ElementTree

ANDROID = "{http://schemas.android.com/apk/res/android}"
MAIN = "android.intent.action.MAIN"
HOME = "android.intent.category.HOME"
DEFAULT = "android.intent.category.DEFAULT"
LEANBACK = "android.intent.category.LEANBACK_LAUNCHER"
PACKAGE = "app.lumen.tv"
ACTIVITY = PACKAGE + ".MainActivity"
REDIRECT_SERVICE = PACKAGE + ".service.HomeRedirectService"
ACCESSIBILITY_ACTION = "android.accessibilityservice.AccessibilityService"
ACCESSIBILITY_PERMISSION = "android.permission.BIND_ACCESSIBILITY_SERVICE"
ACCESSIBILITY_METADATA = "android.accessibilityservice"
REDIRECT_RESOURCE = "@xml/home_redirect_service"
REDIRECT_XML = Path(__file__).resolve().parents[2] / "app/src/main/res/xml/home_redirect_service.xml"

# Source contract: the launcher currently needs only discovery/usage ordering,
# the system-program provider and optional HTTPS provider artwork. A new
# permission or external component requires an intentional policy review.
SOURCE_PERMISSIONS = {
    "android.permission.PACKAGE_USAGE_STATS",
    "android.permission.READ_TV_LISTINGS",
    "android.permission.INTERNET",
}
SOURCE_EXPORTED_COMPONENTS = {
    ("activity", ".MainActivity"),
    ("activity", ACTIVITY),
    ("service", ".service.HomeRedirectService"),
    ("service", REDIRECT_SERVICE),
}


def names(element, tag):
    return {child.get(ANDROID + "name") for child in element.findall(tag)}


def matches_intent(intent, categories):
    return MAIN in names(intent, "action") and categories <= names(intent, "category")


def verify_redirect_policy(policy):
    # Exact allowlist: no additional event types/packages, window-content capability,
    # gesture/key capabilities, or flags may be introduced silently.
    expected = {ANDROID + key: value for key, value in {
        "accessibilityEventTypes": "typeWindowStateChanged",
        "packageNames": "com.google.android.apps.tv.launcherx",
        "accessibilityFeedbackType": "feedbackGeneric",
        "notificationTimeout": "0",
        "canRetrieveWindowContent": "false",
        "description": "@string/home_redirect_description",
        "summary": "@string/home_redirect_summary",
    }.items()}
    if policy.tag != "accessibility-service" or policy.attrib != expected or list(policy):
        return ["Home redirect XML must exactly match the narrow stock-window event policy"]
    return []


def verify(manifest, source_only):
    errors = []

    if not source_only and manifest.get("package") != PACKAGE:
        errors.append("Application ID must be " + PACKAGE)

    applications = manifest.findall("application")
    if len(applications) != 1:
        errors.append("Exactly one application declaration is required")
    else:
        application = applications[0]
        for name in ("allowBackup", "usesCleartextTraffic"):
            if application.get(ANDROID + name) != "false":
                errors.append("Application android:" + name + " must explicitly be false")

    if source_only:
        for child in manifest:
            if child.tag.startswith("uses-permission"):
                permission = child.get(ANDROID + "name")
                if child.tag != "uses-permission" or permission not in SOURCE_PERMISSIONS:
                    errors.append("Unreviewed source permission declaration: " + str(permission))
        if len(applications) == 1:
            for component in applications[0]:
                if component.tag not in {"activity", "activity-alias", "service", "receiver", "provider"}:
                    continue
                identity = component.tag, component.get(ANDROID + "name")
                if identity not in SOURCE_EXPORTED_COMPONENTS and component.get(ANDROID + "exported") != "false":
                    errors.append("Unreviewed external component declaration: " + str(identity))

    activity = next(
        (
            item
            for item in manifest.findall("application/activity")
            if item.get(ANDROID + "name") in {".MainActivity", ACTIVITY}
        ),
        None,
    )
    if activity is None:
        errors.append("Missing activity " + ACTIVITY)
    else:
        if activity.get(ANDROID + "exported") != "true":
            errors.append("MainActivity must be exported")
        if activity.get(ANDROID + "launchMode") != "singleTask":
            errors.append("MainActivity must use singleTask")
        filters = activity.findall("intent-filter")
        if not any(matches_intent(item, {HOME, DEFAULT}) and
                   LEANBACK not in names(item, "category") for item in filters):
            errors.append("Missing dedicated MAIN + HOME + DEFAULT filter")
        if not any(matches_intent(item, {LEANBACK}) and
                   HOME not in names(item, "category") for item in filters):
            errors.append("Missing separate MAIN + LEANBACK_LAUNCHER filter")

    for permission in ("PACKAGE_USAGE_STATS", "READ_TV_LISTINGS"):
        full_permission = "android.permission." + permission
        if full_permission not in names(manifest, "uses-permission"):
            errors.append("Missing permission " + full_permission)

    features = {
        item.get(ANDROID + "name"): item.get(ANDROID + "required", "true")
        for item in manifest.findall("uses-feature")
    }
    if features.get("android.software.leanback") != "true":
        errors.append("Leanback feature must be required")
    if features.get("android.hardware.touchscreen") != "false":
        errors.append("Touchscreen feature must be optional")
    if not any(matches_intent(item, {LEANBACK}) for item in manifest.findall("queries/intent")):
        errors.append("Missing MAIN + LEANBACK_LAUNCHER visibility query")
    if not any(item.get(ANDROID + "authorities") == "android.media.tv"
               for item in manifest.findall("queries/provider")):
        errors.append("Missing TV provider visibility query")

    redirect_count = 0
    for service in manifest.findall("application/service"):
        name = service.get(ANDROID + "name")
        known_redirect = name in {".service.HomeRedirectService", REDIRECT_SERVICE}
        is_accessibility = (
            known_redirect or service.get(ANDROID + "permission") == ACCESSIBILITY_PERMISSION
            or any(ACCESSIBILITY_ACTION in names(item, "action")
                   for item in service.findall("intent-filter"))
            or ACCESSIBILITY_METADATA in names(service, "meta-data")
        )
        if not is_accessibility:
            continue
        if not known_redirect:
            errors.append("Only Lumen's owner-approved Home redirect accessibility service is allowed")
            continue
        redirect_count += 1
        if (service.get(ANDROID + "permission") != ACCESSIBILITY_PERMISSION or
                service.get(ANDROID + "exported") != "true" or
                service.get(ANDROID + "label") != "@string/home_redirect_label"):
            errors.append("Home redirect service must be signature-permission protected and clearly labeled")
        filters = service.findall("intent-filter")
        if (len(filters) != 1 or len(filters[0]) != 1 or
                names(filters[0], "action") != {ACCESSIBILITY_ACTION}):
            errors.append("Home redirect service must have only the exact AccessibilityService binding filter")
        metadata = service.findall("meta-data")
        if (len(metadata) != 1 or metadata[0].attrib != {
                ANDROID + "name": ACCESSIBILITY_METADATA,
                ANDROID + "resource": REDIRECT_RESOURCE}):
            errors.append("Home redirect must bind the verified stock-window-only XML policy")
    if redirect_count != 1:
        errors.append("Exactly one optional Lumen Home redirect service must be declared")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--source-only", action="store_true",
                        help="check declarations before AGP sets the application ID")
    args = parser.parse_args()
    try:
        manifest = ElementTree.parse(args.manifest).getroot()
        redirect_policy = ElementTree.parse(REDIRECT_XML).getroot()
    except (OSError, ElementTree.ParseError) as error:
        parser.exit(2, f"{error}\n")
    errors = verify(manifest, args.source_only) + verify_redirect_policy(redirect_policy)
    for error in errors:
        print(f"FAIL: {error}", file=sys.stderr)
    if errors:
        return 1
    print(f"Launcher manifest checks passed: {args.manifest}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
