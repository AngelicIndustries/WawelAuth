#!/usr/bin/env bash
# Run from any directory. Gradle flags such as --offline apply to each independent project.
set -euo pipefail
cd "$(dirname "$0")/.."

for project in . ports/forge1201 ports/fabric1201; do
    printf '\nBuilding %s\n' "$project"
    ./gradlew -p "$project" build "$@"
done
python3 -B -m pytest -q -p no:cacheprovider tests/harness
