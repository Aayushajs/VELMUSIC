#!/usr/bin/env bash
# Builds, tags and publishes a version. Phones with the app are then offered "Update now".
#
#   scripts/release.sh            uses versionName from app/build.gradle.kts and the notes in docs/RELEASE_INFO.md
#
# Needs: a clean tree on the commit being released, `gh` signed in, app/google-services.json with
# the release's app id, and SANAYU_KEYSTORE_PATH and SANAYU_KEYSTORE_PASSWORD. Every version must have
# the same app id and be signed with the same key, or Android refuses to install it over the last one.
#
# SANAYU_RELEASE_SUFFIX is added to com.sanayu.app when google-services.json knows the app by another id.
set -euo pipefail
cd "$(dirname "$0")/.."

version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
tag="v$version"
suffix="${SANAYU_RELEASE_SUFFIX:-}"
notes=$(awk -v v="## $version" '$0 == v {on=1; next} /^## / {on=0} on' docs/RELEASE_INFO.md)

fail() { echo "Not released: $1" >&2; exit 1; }
[ -n "$notes" ] || fail "docs/RELEASE_INFO.md has no \"## $version\" section"
[ -z "$(git status --porcelain)" ] || fail "commit or discard your changes first"
git fetch -q origin main
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || fail "push this commit to main first"
! gh release view "$tag" >/dev/null 2>&1 || fail "$tag already exists; raise versionName and versionCode"
grep -q "\"com.sanayu.app$suffix\"" app/google-services.json 2>/dev/null || fail "app/google-services.json has no com.sanayu.app$suffix"
[ -f "${SANAYU_KEYSTORE_PATH:-}" ] && [ -n "${SANAYU_KEYSTORE_PASSWORD:-}" ] || fail "set SANAYU_KEYSTORE_PATH and SANAYU_KEYSTORE_PASSWORD"

./gradlew :app:assembleArm64GmsRelease :app:assembleArmeabiGmsRelease "-Dorg.gradle.jvmargs=-Xmx5g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" \
  ${suffix:+"-Psanayu.release.suffix=$suffix"} -Pkotlin.compiler.execution.strategy=in-process --max-workers=4

mkdir -p build/release
apk="build/release/Sanayu-$tag.apk"
old="build/release/Sanayu-$tag-32bit.apk"  # the app looks for this name on 32-bit phones (pickApk)
cp app/build/outputs/apk/arm64Gms/release/*.apk "$apk"
cp app/build/outputs/apk/armeabiGms/release/*.apk "$old"
gh release create "$tag" "$apk" "$old" --target "$(git rev-parse HEAD)" --title "Sanayu $version" --notes "$notes"
echo "Released $tag"
