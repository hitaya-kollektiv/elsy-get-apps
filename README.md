# Elsy Get apps

Elsy Get apps is a modified version of [Aurora Store](https://gitlab.com/AuroraOSS/AuroraStore) 4.8.6 by Aurora OSS. It runs as a service on the Elsy Phone. Elsy uses it to install, update and remove a short fixed list of apps from the Google Play catalogue.

This repository contains source code only. It has no APK, keystore, signing key or certificate file.

## What changed from Aurora Store

- The app has its own application ID and name.
- Four drawable files have new artwork. They are `ic_aurora.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml` and `ic_logo_alt.xml` in `app/src/main/res/drawable/`. All other icon files are unchanged from Aurora Store, including `drawable-v24/ic_launcher_foreground.xml`, the launcher files in the `mipmap` folders and the TV banner.
- The main Aurora Store screens and link handlers are turned off in the Android manifest.
- A content provider lets the phone's system ask for an app, follow its progress, update it and remove it. Callers need a permission that the Elsy Phone system defines.
- The list of apps is fixed in the source. A downloaded app from the list must carry a signing certificate that matches a fingerprint in the source.
- Automatic updates wait for Wi-Fi. A phone that has seen no Wi-Fi for a week may use mobile data.
- The app's HTTP client refuses requests to `auroraoss.com`.
- Notifications open the Elsy app on the phone. `NotificationUtil.kt` contains that app's package name for this purpose.

`ElsyApps.kt` holds eight SHA-256 fingerprints for the app makers' signing certificates. The service compares them with downloaded apps at run time. They are checksums of public certificates. They are not certificates, keys or passwords.

The screens are turned off, so the app has little use on an ordinary Android phone.

## Source version

The source carries the historical version name `4.8.6-elsy.7` and version code `7`. These values identify this source snapshot. They do not announce a release.

| Item | Value |
|---|---|
| Application ID | `com.helloelsy.apps` |
| Upstream version | Aurora Store 4.8.6 |
| Upstream commit | `425156ec0f96de17a07e97a3fee2735b54cff172` |
| Upstream tree | `e684d7362872b055d40fe334c0ea5cffa1a65f4b` |

## What is in this repository

| Path | Content |
|---|---|
| `source/` | 581 whole files, including every file added for Elsy |
| `changes/` | One patch for each of the 20 upstream files that were modified |
| `provenance/SOURCE-MANIFEST.json` | The path, origin and checksum of every file |
| `provenance/UPSTREAM-INPUTS.tsv` | The 26 upstream files that a build also needs |
| `tools/prepare_source.py` | A script that checks the package and prepares the source tree offline |

The package cannot be built without the listed upstream files. 20 of them are unchanged. They include the Gradle wrapper, the Google root certificates and files that contain contact details. The other 6 are modified files that are present here as patches only.

- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/aurora/store/AuroraApp.kt`
- `app/src/main/java/com/aurora/store/data/installer/AppInstaller.kt`
- `app/src/main/java/com/aurora/store/data/network/OkHttpClientModule.kt`
- `app/src/main/res/values/strings.xml`

The patches contain changed lines without surrounding context.

Some upstream files are left out because the release build described here does not use them. These are the store listing texts, project documents, update feed, project templates, CI file and test keystore.

One comment line in `UpdateWorker.kt` was shortened for publication. It referred to an internal document. No code was changed by that edit.

## Build

[BUILD.md](BUILD.md) explains how to collect the upstream files, prepare the source and build an unsigned APK.

## Licence

Elsy Get apps is free software under the GNU General Public License, version 3 or later. See [LICENSE](LICENSE) for the terms and [NOTICE.md](NOTICE.md) for attribution. The software comes without warranty, as the licence describes.

Elsy Get apps is maintained separately from Aurora Store. Product names belong to their owners and are used here to describe the software.
