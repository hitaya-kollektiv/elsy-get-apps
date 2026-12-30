# Build an unsigned APK

This guide prepares a source tree and builds an unsigned APK. You need no keystore, signing key or password.

The full sequence has not been run as written. The guide gives no expected APK checksum and does not claim that your APK will match any other file.

## What you need

- This package, unpacked from an archive or checked out from its repository
- A Mac for step 5. The Gradle verification file lists the Android resource compiler AAPT2 for macOS only (`aapt2-9.5.3-16666295-osx.jar`), so strict verification stops the build on Linux and Windows
- Bash, curl and Git
- Python 3.9 or later
- JDK 21
- Android SDK Platform 37.0 with its licences accepted
- The Android build tools version that the Android Gradle plugin asks for
- Network access for step 2 and for the first Gradle run

Use one new Bash session for all steps. Start in the root folder of this package.

## 1. Check the package

```bash
set -euo pipefail
python3 tools/prepare_source.py --check
```

## 2. Collect the upstream files

The build needs 26 files from Aurora Store that this package lists but does not contain. [provenance/UPSTREAM-INPUTS.tsv](provenance/UPSTREAM-INPUTS.tsv) names each one with its Git blob id and SHA-256. A dash means that only the Git blob id is given.

If you already have a folder with exactly these files, set `INPUTS` to it and go to step 3. Otherwise download each file by its pinned commit. The loop requests only the files in the list.

```bash
INPUTS=../elsy-get-apps-inputs
COMMIT=425156ec0f96de17a07e97a3fee2735b54cff172
mkdir "$INPUTS"
while IFS=$'\t' read -r path blob sha256; do
  mkdir -p "$INPUTS/$(dirname "$path")"
  curl -q --fail --silent --show-error --proto '=https' --tlsv1.2 --output "$INPUTS/$path" \
    "https://gitlab.com/AuroraOSS/AuroraStore/-/raw/$COMMIT/$path"
done < provenance/UPSTREAM-INPUTS.tsv
```

The list includes the Gradle wrapper and the public Google root certificates that the app reads at run time. It does not include the upstream test keystore. No step needs that file.

## 3. Prepare the source tree

This step works offline. Choose an output directory that does not exist yet and lies outside this package.

```bash
python3 tools/prepare_source.py --inputs "$INPUTS" --out ../elsy-get-apps-build
```

The script checks each upstream file against the list, applies the patches and checks every result. It stops if a file differs, is missing or is not in the list. It writes nothing until all files have passed.

## 4. Set the build time

The build stores the time of the latest Git commit in the app. An empty local commit is enough. Do not add any files to it.

```bash
cd ../elsy-get-apps-build
test ! -e .git
test ! -e app/testkey.jks
test ! -e signing.properties
git init -q
GIT_AUTHOR_DATE="@1797450831 +0000" GIT_COMMITTER_DATE="@1797450831 +0000" \
  git -c user.name=build -c user.email=build@localhost -c commit.gpgsign=false \
  -c core.hooksPath=/dev/null commit -q --allow-empty -m "Source time"
test "$(git log -1 --format=%ct)" = 1797450831
```

## 5. Build

| Input | SHA-256 |
|---|---|
| `gradle/wrapper/gradle-wrapper.jar` | `497c8c2a7e5031f6aa847f88104aa80a93532ec32ee17bdb8d1d2f67a194a9c7` |
| Gradle 9.6.0 distribution | `bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01` |
| `gradle/verification-metadata.xml` | `e1fe516886b6bc35ebe9097bbe11f30fd525c9dde9335fec8a8e2b6f0aeb4b2d` |

Step 3 has checked the wrapper and the verification file. The wrapper checks the Gradle distribution when it downloads it. Gradle then checks the libraries against the verification file.

Set `JAVA_HOME` to JDK 21, `ANDROID_HOME` to your Android SDK and `GRADLE_USER_HOME` to a new folder. Then run this one task.

```bash
: "${JAVA_HOME:?}" "${ANDROID_HOME:?}" "${GRADLE_USER_HOME:?}"
export JAVA_HOME ANDROID_HOME GRADLE_USER_HOME
bash ./gradlew --no-daemon --console=plain --dependency-verification strict \
  -Pandroid.builder.sdkDownload=false \
  -PelsyVersionCode=7 -PelsyVersionName=4.8.6-elsy.7 \
  :app:assemblePreloadRelease
```

If a library is missing from the verification file or has another checksum, stop there. Keep verification on and leave the file unchanged.

Pass both version values. The build silently uses other defaults without them. The values shown here belong to the historical source version.

Android treats packages with the same application ID as the same app and normally refuses an update signed with a different key. A fork can avoid this conflict by using its own application ID and version numbers. This is a technical suggestion only.

The expected output is `app/build/outputs/apk/preload/release/app-preload-release-unsigned.apk`. Android normally refuses to install an unsigned APK. Signing and installation are outside this guide.

Run only the release task above. Debug tasks refer to the upstream test keystore, which the prepared tree leaves out.
