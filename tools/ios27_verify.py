#!/usr/bin/env python3
"""Offline source/resource/security checks for the iOS 27 Android app modules."""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
APPS = ROOT / "packages" / "apps"
MODULES = ("Ios27Settings", "Ios27Launcher", "Ios27Clock", "Ios27AppStore", "SiriAssistant")
RESOURCE_TYPES = {"anim", "animator", "array", "attr", "bool", "color", "dimen", "drawable", "font", "id", "integer", "layout", "menu", "mipmap", "plurals", "raw", "string", "style", "xml", "navigation"}


def module_block(text: str, module: str) -> str | None:
    match = re.search(r"(?:android_app|android_library)\s*\{\s*name:\s*\"" + re.escape(module) + r"\"", text)
    if not match:
        return None
    opening = text.find("{", match.start())
    depth = 0
    for index in range(opening, len(text)):
        if text[index] == "{":
            depth += 1
        elif text[index] == "}":
            depth -= 1
            if depth == 0:
                return text[match.start():index + 1]
    return None


def collect_resources(module_dir: Path) -> dict[str, set[str]]:
    result = {kind: set() for kind in RESOURCE_TYPES}
    res_dir = module_dir / "src" / "main" / "res"
    if not res_dir.exists():
        return result
    for path in res_dir.rglob("*"):
        if not path.is_file():
            continue
        folder = path.parent.name.split("-", 1)[0]
        if folder.startswith("values") and path.suffix == ".xml":
            try:
                root = ET.parse(path).getroot()
            except ET.ParseError:
                continue  # XML parsing reports the precise location separately.
            for node in root.iter():
                name = node.get("name")
                kind = node.tag
                if node.tag == "item":
                    kind = node.get("type", "")
                if name and kind in result:
                    result[kind].add(name)
        elif folder in result:
            result[folder].add(path.stem)
        if path.suffix == ".xml":
            try:
                tree = ET.parse(path)
            except ET.ParseError:
                continue
            for node in tree.getroot().iter():
                for key, value in node.attrib.items():
                    if key.endswith("}id") and value.startswith("@+id/"):
                        result["id"].add(value.rsplit("/", 1)[-1])
    return result


def check_xml_and_resources(errors: list[str]) -> None:
    for module in ("Settings", "Launcher", "Clock", "AppStore", "SiriAssistant"):
        base = APPS / module / "src" / "main"
        if not base.exists():
            errors.append(f"Missing module source directory: {base.relative_to(ROOT)}")
            continue
        resources = collect_resources(APPS / module)
        xml_files = list(base.rglob("*.xml"))
        for path in xml_files:
            try:
                ET.parse(path)
            except ET.ParseError as exc:
                errors.append(f"Malformed XML {path.relative_to(ROOT)}:{exc.position[0]}:{exc.position[1]}: {exc}")
                continue
            for kind, name in re.findall(r"(?<![\w])@(?:\+)?([A-Za-z_][\w]*)/([A-Za-z_][\w.]*)", path.read_text(encoding="utf-8")):
                if kind in ("android", "*android") or name in ("null", "empty"):
                    continue
                if kind in resources and name not in resources[kind]:
                    errors.append(f"Unresolved resource @{kind}/{name} in {path.relative_to(ROOT)}")
        for path in base.rglob("*.kt"):
            text = path.read_text(encoding="utf-8")
            for kind, name in re.findall(r"(?<!android\.)\bR\.(color|drawable|layout|string|style|id)\.([A-Za-z_][\w]*)", text):
                if name not in resources.get(kind, set()):
                    errors.append(f"Unresolved R.{kind}.{name} in {path.relative_to(ROOT)}")
    for path in APPS.rglob("AndroidManifest.xml"):
        try:
            ET.parse(path)
        except ET.ParseError as exc:
            errors.append(f"Malformed manifest {path.relative_to(ROOT)}:{exc.position[0]}:{exc.position[1]}: {exc}")


def check_soong(errors: list[str]) -> None:
    bp_path = APPS / "Android.bp"
    if not bp_path.is_file():
        errors.append("Missing packages/apps/Android.bp")
        return
    text = bp_path.read_text(encoding="utf-8")
    def validate(module: str, stack: tuple[str, ...] = ()) -> None:
        if module in stack:
            errors.append(f"Android.bp dependency cycle: {' -> '.join((*stack, module))}")
            return
        block = module_block(text, module)
        if block is None:
            errors.append(f"Android.bp has no balanced module block named {module}")
            return
        for source in re.findall(r"\"([^\"]+\.kt)\"", block):
            path = APPS / source
            if not path.is_file():
                errors.append(f"{module}: missing Kotlin source {source}")
        for resource_dir in re.findall(r"\"([^\"]+/res)\"", block):
            if not (APPS / resource_dir).is_dir():
                errors.append(f"{module}: missing resource directory {resource_dir}")
        for dependency in re.findall(r"\"([^\"]+)\"", re.search(r"static_libs\s*:\s*\[(.*?)\]", block, re.S).group(1) if re.search(r"static_libs\s*:\s*\[(.*?)\]", block, re.S) else ""):
            if module_block(text, dependency):
                validate(dependency, (*stack, module))
            else:
                errors.append(f"{module}: missing static library module {dependency}")

    for module in MODULES:
        validate(module)
    build_top = Path(os.environ.get("ANDROID_BUILD_TOP", ROOT))
    product_file = build_top / "device/xiaomi/fog/ios27_fog.mk"
    if product_file.is_file():
        product_text = product_file.read_text(encoding="utf-8")
        for module in MODULES:
            if not any(line.strip().rstrip(chr(92)).strip() == module for line in product_text.splitlines()):
                errors.append(f"{product_file}: module {module} is not listed in PRODUCT_PACKAGES")
    else:
        print("NOTE: device/xiaomi/fog/ios27_fog.mk not present here; product membership/lunch registration will be checked by the full-tree build.")


def check_security(errors: list[str]) -> None:
    siri = APPS / "SiriAssistant" / "src" / "main"
    settings = APPS / "Settings" / "src" / "main" / "SiriSettingsActivity.kt"
    store = siri / "ApiKeyStore.kt"
    provider = siri / "SiriConfigProvider.kt"
    config = siri / "SiriConfig.kt"
    client = siri / "SiriAiClient.kt"
    manifest = siri / "AndroidManifest.xml"
    required = (store, provider, config, client, manifest, settings)
    if any(not item.is_file() for item in required):
        errors.append("Credential contract sources are incomplete")
        return
    store_text, provider_text = store.read_text(), provider.read_text()
    settings_text, config_text = settings.read_text(), config.read_text()
    manifest_text = manifest.read_text()
    migration_start = settings_text.find("private fun migrateLegacyApiKey")
    migration_end = settings_text.find("private fun saveApiKey", migration_start)
    migration_block = settings_text[migration_start:migration_end] if migration_start >= 0 and migration_end > migration_start else ""
    migration_order_ok = 0 <= migration_block.find("METHOD_SAVE") < migration_block.find("getBoolean(ApiKeyStore.EXTRA_RESULT)") < migration_block.find('remove("api_key").commit()')
    requirements = {
        "AES-GCM implementation": "AES/GCM/NoPadding" in store_text,
        "AndroidKeyStore key authority": '"AndroidKeyStore"' in store_text,
        "separate IV/ciphertext fields": "KEY_IV" in store_text and "KEY_CIPHERTEXT" in store_text,
        "clear removes encrypted fields and Keystore alias": ".remove(KEY_IV).remove(KEY_CIPHERTEXT)" in store_text and "deleteEntry(ALIAS)" in store_text,
        "signature permission enforced by provider": "enforceCallingPermission" in provider_text and "protectionLevel=\"signature\"" in manifest_text,
        "Siri config has no API key member": "api_key" not in config_text,
        "Settings does not serialize API key": 'put("api_key"' not in settings_text and 'putString("api_key"' not in settings_text,
        "legacy migration removes plaintext only after encrypted-save confirmation": migration_order_ok,
        "shared non-secret visual preference writers/readers": all('"ios27_ui_preferences"' in path.read_text(encoding="utf-8") for path in (APPS / "Settings/src/main/SettingsHomeActivity.kt", APPS / "Launcher/src/main/LauncherActivity.kt", APPS / "Clock/src/main/ClockActivity.kt", APPS / "AppStore/src/main/StoreActivity.kt", siri / "SiriEdgeGlowView.kt")),
        "visual preferences persisted as non-secret JSON booleans": all(f'"{key}"' in (APPS / "Settings/src/main/SettingsHomeActivity.kt").read_text(encoding="utf-8") for key in ("reduce_motion", "reduce_transparency", "increase_contrast")),

        "Siri config JSON key contract present": '"ios27_siri_config"' in config_text or '"ios27_siri_config"' in settings_text,
        "Keystore preference contract present": '"ios27_siri_keystore"' in store_text,
        "client retrieves key through encrypted store": "ApiKeyStore(context).read()" in client.read_text(encoding="utf-8"),
        "AES-GCM IV is persisted separately": "cipher.iv" in store_text and "putString(KEY_IV" in store_text,
    }
    for description, passed in requirements.items():
        if not passed:
            errors.append(f"Security contract failed: {description}")
    if re.search(r"result\.put(?:String|CharSequence)\([^\n]*(?:EXTRA_API_KEY|apiKey)", provider_text):
        errors.append("Provider appears to return raw API-key material")
    for path in APPS.rglob("*.kt"):
        if re.search(r'''(?:putString|put)\(\s*[\"']api_key[\"']''', path.read_text(encoding="utf-8")):
            errors.append(f"Possible plaintext API-key persistence in {path.relative_to(ROOT)}")
    logging_sources = list(siri.glob("*.kt")) + list((APPS / "Settings" / "src" / "main").glob("*.kt"))
    for path in logging_sources:
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if re.search(r"\b(?:Log\.[vdiwe]|println)\s*\([^\n]*(?:apiKey|api_key_value)", line):
                errors.append(f"Possible API-key logging at {path.relative_to(ROOT)}:{number}")


def tool_path(name: str) -> str | None:
    found = shutil.which(name)
    if found:
        return found
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk and name in {"aapt2", "d8", "apksigner"}:
        matches = sorted((Path(sdk) / "build-tools").glob(f"*/{name}"), reverse=True)
        if matches:
            return str(matches[0])
    return None


def report_environment() -> bool:
    print("Build environment detection:")
    names = ("kotlinc", "aapt2", "d8", "apksigner", "adb", "m", "shellcheck")
    for name in names:
        print(f"  {name}: {tool_path(name) or 'not found'}")
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    print(f"  ANDROID_HOME/ANDROID_SDK_ROOT: {sdk or 'not set'}")
    configured_top = os.environ.get("ANDROID_BUILD_TOP")
    candidates = [Path(configured_top)] if configured_top else [ROOT, *ROOT.parents]
    envsetup = next((candidate / "build/envsetup.sh" for candidate in candidates if (candidate / "build/envsetup.sh").is_file()), None)
    print(f"  Android build tree: {envsetup if envsetup else 'not detected'}")
    full_tree = envsetup is not None
    print("  Full Soong tree available: " + ("yes" if full_tree else "no"))
    return full_tree


def compile_resources_with_aapt2() -> bool:
    aapt2 = tool_path("aapt2")
    if not aapt2:
        print("aapt2 resource compilation: skipped (aapt2 not found)")
        return True
    output_dir = ROOT / "out" / "ios27-verification" / "aapt2"
    output_dir.mkdir(parents=True, exist_ok=True)
    modules = {"Settings": "Ios27Settings", "Launcher": "Ios27Launcher", "Clock": "Ios27Clock", "AppStore": "Ios27AppStore"}
    ok = True
    for folder, target in modules.items():
        resource_dir = APPS / folder / "src" / "main" / "res"
        artifact = output_dir / f"{target}-resources.zip"
        command = [aapt2, "compile", "--dir", str(resource_dir), "-o", str(artifact)]
        result = subprocess.run(command, cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=False)
        if result.returncode == 0 and artifact.is_file():
            print(f"PASS: aapt2 resource compile {target}: {artifact.relative_to(ROOT)}")
        else:
            ok = False
            print(f"FAIL: aapt2 resource compile {target}:\n{result.stdout}")
    return ok


def run_build() -> int:
    script = ROOT / "tools" / "build_ios27_fog.sh"
    return subprocess.run(["bash", str(script)], cwd=ROOT, check=False).returncode


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build", action="store_true", help="run the real Soong build wrapper (requires an integrated AOSP/LineageOS tree)")
    args = parser.parse_args()
    print(f"Repository: {ROOT}")
    errors: list[str] = []
    check_soong(errors)
    check_xml_and_resources(errors)
    check_security(errors)
    if errors:
        print("\nFAIL: source validation found issues:")
        for error in errors:
            print(f"  - {error}")
    else:
        print("PASS: Soong targets, Kotlin sources, manifests, XML resources, and security contracts")
    full_tree = report_environment()
    resources_ok = compile_resources_with_aapt2()
    if args.build:
        if errors or not resources_ok:
            print("Build skipped because source/resource validation failed.")
            return 1
        return run_build()
    print("\nNo Android compilation is claimed by the offline checks.")
    if full_tree:
        print("For the actual target build, rerun with: python3 tools/ios27_verify.py --build")
    else:
        print("To build, integrate this repository at the Android tree root, install/configure the AOSP/LineageOS build environment, then run:")
        print("  source build/envsetup.sh && lunch ios27_fog-userdebug && m Ios27Settings Ios27Launcher Ios27Clock Ios27AppStore SiriAssistant")
        print("SDK-only aapt2/d8/apksigner availability does not replace Soong, framework classes, platform signing, or the complete Android source tree.")
    return 1 if errors or not resources_ok else 0


if __name__ == "__main__":
    sys.exit(main())
