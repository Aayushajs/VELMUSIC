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
grep -q "\"version\": \"$version\"" docs/changelog.json || fail "docs/changelog.json, which the update message in the app shows, is not about $version"
[ -z "$(git status --porcelain)" ] || fail "commit or discard your changes first"
git fetch -q origin main
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || fail "push this commit to main first"
! gh release view "$tag" >/dev/null 2>&1 || fail "$tag already exists; raise versionName and versionCode"
grep -q "\"com.sanayu.app$suffix\"" app/google-services.json 2>/dev/null || fail "app/google-services.json has no com.sanayu.app$suffix"
[ -f "${SANAYU_KEYSTORE_PATH:-}" ] && [ -n "${SANAYU_KEYSTORE_PASSWORD:-}" ] || fail "set SANAYU_KEYSTORE_PATH and SANAYU_KEYSTORE_PASSWORD"

./gradlew :app:assembleArm64GmsRelease :app:assembleArmeabiGmsRelease "-Dorg.gradle.jvmargs=-Xmx5g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" \
  ${suffix:+"-Psanayu.release.suffix=$suffix"} -Pkotlin.compiler.execution.strategy=in-process --max-workers=4

# Calls stop the app without this class, and only in a minified build: 1.1.3 went out like that.
for each in app/build/outputs/apk/{arm64,armeabi}Gms/release/*.apk; do
  unzip -p "$each" 'classes*.dex' | grep -a 'Lorg/jni_zero/JniZero;' >/dev/null || fail "$each lacks a part of the WebRTC library"
done

# The native part of calls is fetched from this release by the app, which takes only the file its APK names.
calls=(app/build/outputs/calls/arm64GmsRelease/calls-arm64-v8a.xz app/build/outputs/calls/armeabiGmsRelease/calls-armeabi-v7a.xz)
flavors=(arm64 armeabi)
for i in 0 1; do
  named=$(unzip -p app/build/outputs/apk/${flavors[$i]}Gms/release/*.apk assets/calls.txt)
  [ "$named" = "$(sha256sum < "${calls[$i]}" | cut -d' ' -f1)
https://github.com/$(gh repo view --json nameWithOwner -q .nameWithOwner)/releases/download/$tag/$(basename "${calls[$i]}")" ] || fail "the ${flavors[$i]} APK names another call library than ${calls[$i]}"
done

mkdir -p build/release
apk="build/release/Sanayu-$tag.apk"
# The app looks for "-32bit" on 32-bit phones (pickApk). Up to 1.1.1 it takes the first APK listed, and GitHub
# lists them by name, so this one has to sort after the other.
old="build/release/Sanayu32-$tag-32bit.apk"
cp app/build/outputs/apk/arm64Gms/release/*.apk "$apk"
cp app/build/outputs/apk/armeabiGms/release/*.apk "$old"
gh release create "$tag" "$apk" "$old" docs/changelog.json "${calls[@]}" --draft --target "$(git rev-parse HEAD)" --title "Sanayu $version" --notes "$notes"
first=$(gh release view "$tag" --json assets -q '[.assets[].name | select(endswith(".apk"))][0]')
[ "$first" = "$(basename "$apk")" ] || fail "$tag is still a draft: GitHub lists $first first, and 1.1.1 would install it on every phone"
gh release edit "$tag" --draft=false --latest
echo "Released $tag"
