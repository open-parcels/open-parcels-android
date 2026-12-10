#!/usr/bin/env bash
# Builds the signed release APK on the NAS: copies the release key from
# ~/.config/open-parcels-android (outside the repo, not visible inside the buildbox) to a
# private temporary folder the buildbox can read, builds, lints, tests, then deletes the copy.
# Output: dist/open-parcels-<version>-release.apk. Run from the t3code container.
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
keys=${OPENPARCELS_KEYS:-$HOME/.config/open-parcels-android}
[[ -f $keys/keystore.properties && -f $keys/release.jks ]] || { echo "no release key in $keys" >&2; exit 1; }
tmp=$(mktemp -d /mnt/tertiary_cache/t3/tmp/op-sign.XXXXXX)
trap 'rm -rf "$tmp"' EXIT
chmod 700 "$tmp"
install -m 600 "$keys/keystore.properties" "$keys/release.jks" "$tmp/"
NAS_HEAVY_LOCKED=${NAS_HEAVY_LOCKED:-} ~/scripts/nas-heavy -l open-parcels-android -w 7000 -- ~/scripts/bb bash -c \
  "cd $repo && OPENPARCELS_SIGNING_PROPERTIES=$tmp/keystore.properties scripts/build.sh assembleRelease lintRelease testReleaseUnitTest"
version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' "$repo/app/build.gradle.kts")
mkdir -p "$repo/dist"
cp "$repo/app/build/outputs/apk/release/app-release.apk" "$repo/dist/open-parcels-$version-release.apk"
echo "$repo/dist/open-parcels-$version-release.apk"
