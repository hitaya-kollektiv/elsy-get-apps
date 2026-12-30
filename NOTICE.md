# Notices

Elsy Get apps is based on Aurora Store 4.8.6 by Aurora OSS. It was changed for the Elsy Phone in December 2026. The patches in `changes/` and the files marked `added` in the manifest show the changes.

## Licence of this project

Aurora Store and the changes in this repository are licensed under the GNU General Public License, version 3 or later. The full text is in [LICENSE](LICENSE). The documents and the script added for this repository use the same licence.

Some files carry another licence in their header. The licence texts are in `source/LICENSES/`.

## Upstream copyright holders

These names come from the upstream source files and licence records.

| Holder | Licence | Scope |
|---|---|---|
| Aurora OSS | GPL-3.0-or-later | Aurora Store |
| The Calyx Institute | GPL-3.0-or-later | Aurora Store |
| Rahul Kumar Patel | GPL-3.0-or-later | Aurora Store |
| grrfe | GPL-3.0-or-later | Aurora Store |
| Aurora Store translators | GPL-3.0-or-later | Translations |
| Dominik Schürmann | Apache-2.0 | Privileged service interfaces |
| Material Design Authors and Google LLC | Apache-2.0 | Icons |
| The Android Open Source Project | Apache-2.0 | Icons |
| SVG Repo | CC0-1.0 | Icons |
| Google Trust Services LLC | CC0-1.0 | Root certificate file, not included here |
| Gradle, Inc. and the original wrapper authors | Apache-2.0 | Gradle wrapper, partly included here |

The original notices stay in place in the unchanged source files. Four drawable files, `ic_aurora.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml` and `ic_logo_alt.xml`, have new artwork and a new header. Their patches show the earlier Aurora OSS notices.

Files listed in `provenance/UPSTREAM-INPUTS.tsv` keep their original notices, which are present in the prepared source tree. Upstream licence records for files without a header are in `source/REUSE.toml`. That file also names some upstream files that this package leaves out.

The upstream readme, disclaimer, policy and changelog are not copied here. They are available in [Aurora Store at the pinned commit](https://gitlab.com/AuroraOSS/AuroraStore/-/tree/425156ec0f96de17a07e97a3fee2735b54cff172).

One comment line in `UpdateWorker.kt` differs from the reviewed source. A reference to an internal document was removed for publication. No code was changed by that edit.

Libraries that Gradle downloads have their own licences.
