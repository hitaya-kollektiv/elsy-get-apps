#!/usr/bin/env python3
# Added for Elsy Get apps, 2026.
# SPDX-License-Identifier: GPL-3.0-or-later
"""Check this package and prepare a buildable source tree offline.

Check the package only
    python3 tools/prepare_source.py --check

Prepare a source tree from a folder with the listed upstream files
    python3 tools/prepare_source.py --inputs FOLDER --out NEW_DIRECTORY

provenance/UPSTREAM-INPUTS.tsv lists the upstream files. The folder must hold
those files under the same relative paths and nothing else. The script uses no
network and no Git, and it never overwrites a file.
Python 3.9 or later, standard library only.
"""
import argparse
import hashlib
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MANIFEST = "provenance/SOURCE-MANIFEST.json"
INPUTS = "provenance/UPSTREAM-INPUTS.tsv"
HUNK = re.compile(rb"@@ -(\d+),(\d+) \+(\d+),(\d+) @@\n")
NO_NEWLINE = b"\\ No newline at end of file\n"


class Problem(Exception):
    """A check failed."""


def need(ok, message):
    if not ok:
        raise Problem(message)


def blob_id(data):
    """The id Git gives to a file with this content."""
    return hashlib.sha1(b"blob %d\0" % len(data) + data).hexdigest()


def split_lines(data):
    parts = data.split(b"\n")
    lines = [part + b"\n" for part in parts[:-1]]
    return lines + [parts[-1]] if parts[-1] else lines


def safe_path(path):
    parts = path.split("/")
    need(not any(p in ("", ".", "..") or p.lower() == ".git" for p in parts)
         and "\\" not in path and all(ord(c) >= 32 for c in path), "unsafe path in manifest")


def read_file(root, rel):
    path = os.path.join(root, *rel.split("/"))
    need(os.path.isfile(path) and not os.path.islink(path), "missing file " + rel)
    with open(path, "rb") as f:
        return f.read()


def files_below(root, top=""):
    """Relative paths of all files. Links are refused and nothing is opened."""
    for folder, folders, files in os.walk(os.path.join(root, top)):
        for name in folders + files:
            need(not os.path.islink(os.path.join(folder, name)), "unexpected link")
        for name in files:
            yield os.path.relpath(os.path.join(folder, name), root).replace(os.sep, "/")


def apply_patch(old, patch, path):
    """Apply a patch without context lines. Every removed line must match."""
    rows, name = split_lines(patch), path.encode("utf-8")
    need(rows[:2] == [b"--- a/" + name + b"\n", b"+++ b/" + name + b"\n"],
         "patch header " + path)
    source, out, done, at = split_lines(old), [], 0, 2

    def take(sign, count):
        nonlocal at
        lines = []
        for _ in range(count):
            need(at < len(rows) and rows[at][:1] == sign, "patch body " + path)
            line = rows[at][1:]
            at += 1
            if at < len(rows) and rows[at] == NO_NEWLINE:
                line = line[:-1]
                at += 1
            lines.append(line)
        return lines

    while at < len(rows):
        match = HUNK.fullmatch(rows[at])
        need(match, "patch hunk " + path)
        at += 1
        a, a_count, b, b_count = (int(n) for n in match.groups())
        start = a - 1 if a_count else a
        need(done <= start and start + a_count <= len(source), "patch range " + path)
        out += source[done:start]
        need(len(out) == (b - 1 if b_count else b), "patch position " + path)
        need(take(b"-", a_count) == source[start:start + a_count], "patch mismatch " + path)
        out += take(b"+", b_count)
        done = start + a_count
    return b"".join(out + source[done:])


def load_manifest(root):
    manifest = json.loads(read_file(root, MANIFEST).decode("utf-8"))
    need(manifest.get("format") == 1, "manifest format")
    names = set()
    for item in manifest["files"] + manifest["excluded"]:
        safe_path(item["path"])
        need(item["path"].casefold() not in names, "duplicate path in manifest")
        names.add(item["path"].casefold())
    for item in manifest["files"]:
        need(item["kind"] in ("source", "patched", "upstream"), "manifest kind")
        need(item["mode"] in ("100644", "100755"), "manifest mode")
    return manifest


def upstream_inputs(manifest):
    """The upstream files a reader supplies, as (path, Git blob, SHA-256 or a dash)."""
    rows = []
    for item in manifest["files"]:
        if item["kind"] == "upstream":
            rows.append((item["path"], item["blob"], item.get("sha256") or "-"))
        elif item["kind"] == "patched":
            rows.append((item["path"], item["upstream_blob"], item.get("upstream_sha256") or "-"))
    return sorted(rows)


def inputs_table(manifest):
    return "".join("\t".join(row) + "\n" for row in upstream_inputs(manifest)).encode("utf-8")


def check_bytes(path, blob, sha256, data):
    need(blob_id(data) == blob, "Git blob mismatch " + path)
    if sha256 and sha256 != "-":
        need(hashlib.sha256(data).hexdigest() == sha256, "SHA-256 mismatch " + path)


def check_data(item, data):
    check_bytes(item["path"], item["blob"], item.get("sha256"), data)


def check_package(root, manifest):
    """Every shipped source file and patch is present, intact and listed."""
    expected = set()
    for item in manifest["files"]:
        if item["kind"] == "source":
            rel = "source/" + item["path"]
            expected.add(rel)
            check_data(item, read_file(root, rel))
        if item["change"] == "modified":
            rel = "changes/" + item["path"] + ".patch"
            expected.add(rel)
            need(hashlib.sha256(read_file(root, rel)).hexdigest() == item["patch_sha256"],
                 "SHA-256 mismatch " + rel)
    found = set(files_below(root, "source")) | set(files_below(root, "changes"))
    need(found == expected, "package file list differs from manifest")
    need(read_file(root, INPUTS) == inputs_table(manifest), "upstream input list differs from manifest")
    return len(expected)


def open_inputs(folder, manifest):
    """Return a reader for a folder that holds exactly the listed upstream files."""
    need(os.path.isdir(folder), "input folder not found")
    listed = {row[0]: row for row in upstream_inputs(manifest)}
    found = set()
    for rel in files_below(folder):
        if rel.rsplit("/", 1)[-1] == ".DS_Store":
            continue
        need(rel in listed, "the input folder has a file that is not in the list")
        found.add(rel)
    missing = sorted(set(listed) - found)
    need(not missing, "%d input files are missing, first %s" % (len(missing), missing[:1]))

    def read(path):
        need(path in listed, "file not in the input list " + path)
        return read_file(folder, path)

    return read


def assemble(root, manifest, read_input):
    """Return the checked (item, bytes) list without writing. read_input(path) returns bytes."""
    excluded = {item["path"] for item in manifest["excluded"]}
    inputs = {row[0]: row for row in upstream_inputs(manifest)}
    results = []
    for item in manifest["files"]:
        path = item["path"]
        need(path not in excluded, "excluded path requested " + path)
        if item["kind"] == "source":
            data = read_file(root, "source/" + path)
        else:
            data = read_input(path)
            check_bytes(*inputs[path], data)
            if item["kind"] == "patched":
                data = apply_patch(data, read_file(root, "changes/" + path + ".patch"), path)
        check_data(item, data)
        results.append((item, data))
    return results


def prepare(root, manifest, out, read_input):
    """Write the tree to a new directory after every file has passed its check."""
    results = assemble(root, manifest, read_input)
    need(not os.path.lexists(out), "output directory already exists")
    os.mkdir(out)
    for item, data in results:
        target = os.path.join(out, *item["path"].split("/"))
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "xb") as f:
            f.write(data)
        os.chmod(target, 0o755 if item["mode"] == "100755" else 0o644)
    for item, _ in results:
        check_data(item, read_file(out, item["path"]))
    return len(results)


def prepare_from_folder(root, manifest, folder, out):
    out = os.path.abspath(out)
    need(os.path.isdir(os.path.dirname(out)), "the parent of the output directory does not exist")
    real = os.path.join(os.path.realpath(os.path.dirname(out)), os.path.basename(out))
    for other, name in ((root, "this package"), (folder, "the input folder")):
        other = os.path.realpath(other)
        need(os.path.commonpath([real, other]) != other, "choose an output directory outside " + name)
    return prepare(root, manifest, out, open_inputs(folder, manifest))


def main():
    parser = argparse.ArgumentParser(description="Check this package and prepare its source tree offline.")
    parser.add_argument("--check", action="store_true", help="check the package only")
    parser.add_argument("--inputs", help="folder with exactly the listed upstream files")
    parser.add_argument("--out", help="new directory for the prepared tree")
    args = parser.parse_args()
    if args.check == bool(args.inputs or args.out) or bool(args.inputs) != bool(args.out):
        parser.error("use --check alone, or use --inputs together with --out")
    manifest = load_manifest(ROOT)
    print("package ok, %d files checked" % check_package(ROOT, manifest))
    if args.check:
        print("%d upstream files are needed to prepare the tree" % len(upstream_inputs(manifest)))
        return
    print("source ok, %d files written" % prepare_from_folder(ROOT, manifest, args.inputs, args.out))


if __name__ == "__main__":
    try:
        main()
    except Problem as problem:
        print("Stopped. " + str(problem), file=sys.stderr)
        sys.exit(1)
    except OSError as error:
        print("Stopped. File error. " + str(error.strerror), file=sys.stderr)
        sys.exit(1)
