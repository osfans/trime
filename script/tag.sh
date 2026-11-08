#!/usr/bin/env bash

# SPDX-FileCopyrightText: 2015 - 2026 Rime community
#
# SPDX-License-Identifier: GPL-3.0-or-later

# Create the changelog commit for a release and tag it.

set -euo pipefail

die() { printf 'error: %s\n' "$*" >&2; exit 1; }

cd "$(git rev-parse --show-toplevel 2>/dev/null)" || \
	die "not inside a git repository"
branch=$(git symbolic-ref --short -q HEAD) || \
	die "HEAD is detached"

version=$(sed -n \
	's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' \
	app/build.gradle.kts)
version=${version#v}
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || \
	die "invalid version: $version (expected X.Y.Z)"
tag="v$version"

git show-ref --verify --quiet "refs/tags/$tag" && \
	die "tag $tag already exists"

make cliff TAG="$tag"

if ! git diff --quiet -- CHANGELOG.md; then
	git commit -m "chore: add $version changelog" \
		-- CHANGELOG.md
fi

git tag -a "$tag" -m "$tag"

printf 'Created %s. Push it with:\n  git push origin %s %s\n' \
	"$tag" "$branch" "$tag"
