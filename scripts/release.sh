#!/usr/bin/env bash
# Pubblica una nuova build.
# Uso: scripts/release.sh <tag> <versionName> "<note di rilascio>"
# Esempio: scripts/release.sh fase-01-build-2 0.1.1 "Solo testo e versione cambiati."
#
# Incrementa versionCode, fa commit, crea il tag annotato e fa push di branch e tag.
# GitHub Actions costruisce l'APK firmato e crea la release; l'app la trova col tasto Aggiorna.
set -euo pipefail
cd "$(dirname "$0")/.."

TAG=${1:?tag mancante, es. fase-01-build-2}
NAME=${2:?versionName mancante, es. 0.1.1}
NOTES=${3:?note di rilascio mancanti}

[[ "$TAG" =~ ^fase-[0-9]{2}-build-[0-9]+$ ]] || { echo "Tag non valido: $TAG"; exit 1; }
git diff --quiet && git diff --cached --quiet || { echo "Ci sono modifiche non committate."; exit 1; }

CODE=$(( $(grep '^versionCode=' version.properties | cut -d= -f2) + 1 ))
sed -i "s/^versionCode=.*/versionCode=$CODE/; s/^versionName=.*/versionName=$NAME/" version.properties

git add version.properties
git commit -m "Release $TAG (build $CODE, $NAME)"
git tag -a "$TAG" -m "$NOTES"
BRANCH=$(git rev-parse --abbrev-ref HEAD)
git push origin "$BRANCH"
git push origin "$TAG"
echo "Pubblicata $TAG con versionCode $CODE."
