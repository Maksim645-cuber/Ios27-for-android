#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -n "${ANDROID_BUILD_TOP:-}" ]]; then
  BUILD_TOP="$ANDROID_BUILD_TOP"
else
  BUILD_TOP="$REPO_ROOT"
  candidate="$REPO_ROOT"
  while [[ "$candidate" != "/" ]]; do
    if [[ -f "$candidate/build/envsetup.sh" ]]; then
      BUILD_TOP="$candidate"
      break
    fi
    candidate="$(dirname "$candidate")"
  done
fi
ENVSETUP="$BUILD_TOP/build/envsetup.sh"
TARGETS=(Ios27Settings Ios27Launcher Ios27Clock Ios27AppStore SiriAssistant)

if [[ ! -f "$ENVSETUP" ]]; then
  echo "ERROR: no full Android build tree found at $BUILD_TOP (missing build/envsetup.sh)." >&2
  echo "Integrate this repository into a complete AOSP/LineageOS checkout, set ANDROID_BUILD_TOP, then rerun:" >&2
  echo "  source build/envsetup.sh && lunch ios27_fog-userdebug && m ${TARGETS[*]}" >&2
  exit 2
fi
if [[ ! -f "$BUILD_TOP/packages/apps/Android.bp" ]]; then
  echo "ERROR: $BUILD_TOP/packages/apps/Android.bp is missing; the ios27 app modules are not integrated at the expected tree path." >&2
  echo "Place/sync this repository's packages/apps contents into the Android tree before building." >&2
  exit 2
fi
for target in "${TARGETS[@]}"; do
  if ! grep -Eq "name:[[:space:]]*\"${target}\"" "$BUILD_TOP/packages/apps/Android.bp"; then
    echo "ERROR: target $target was not found in $BUILD_TOP/packages/apps/Android.bp" >&2
    exit 2
  fi
done
while IFS= read -r source; do
  if [[ ! -f "$BUILD_TOP/packages/apps/$source" ]]; then
    echo "ERROR: Android tree is missing module source $source" >&2
    echo "Sync/copy this repository's packages/apps sources into $BUILD_TOP/packages/apps before building." >&2
    exit 2
  fi
done < <(grep -oE '"[A-Za-z0-9_./-]+\.kt"' "$REPO_ROOT/packages/apps/Android.bp" | tr -d '"')
while IFS= read -r resource_dir; do
  if [[ ! -d "$BUILD_TOP/packages/apps/$resource_dir" ]]; then
    echo "ERROR: Android tree is missing module resources $resource_dir" >&2
    exit 2
  fi
done < <(grep -oE '"[A-Za-z0-9_./-]+/res"' "$REPO_ROOT/packages/apps/Android.bp" | tr -d '"')
PRODUCT_CONFIG="$BUILD_TOP/device/xiaomi/fog/ios27_fog.mk"
if [[ -f "$PRODUCT_CONFIG" ]]; then
  for target in "${TARGETS[@]}"; do
    if ! grep -Eq "^[[:space:]]*${target}[[:space:]]*\\\\?$" "$PRODUCT_CONFIG"; then
      echo "ERROR: $target is not listed in $PRODUCT_CONFIG PRODUCT_PACKAGES" >&2
      exit 2
    fi
  done
else
  echo "NOTE: $PRODUCT_CONFIG not found; lunch ios27_fog-userdebug must be defined by the integrated device tree."
fi

printf 'Using Android build tree: %s\n' "$BUILD_TOP"
printf 'Building modules: %s\n' "${TARGETS[*]}"
cd "$BUILD_TOP"
export ANDROID_BUILD_TOP="$BUILD_TOP"
bash -c 'set -euo pipefail; source build/envsetup.sh; lunch ios27_fog-userdebug; m "$@"' _ "${TARGETS[@]}"

OUT_DIR="${ANDROID_PRODUCT_OUT:-$BUILD_TOP/out/target/product/fog}"
printf '\nBuild command completed. Matching APK artifacts under %s:\n' "$OUT_DIR"
found=0
for target in "${TARGETS[@]}"; do
  while IFS= read -r -d '' artifact; do
    printf '  %s\n' "$artifact"
    found=1
  done < <(find "$OUT_DIR" -type f -name "${target}.apk" -print0 2>/dev/null || true)
done
if [[ "$found" -eq 0 ]]; then
  echo "  No matching APK filenames found. Check Soong output and inspect the product output directory."
fi
