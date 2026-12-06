# AGENTS.md

Instructions for AI agents working on this repository (IngãoCrafts, Forge 1.20.1 mod).

## Mandatory workflow for every change

Every change that touches mod code or resources **must** end with a version bump, a commit, a tag, and a GitHub Release containing the built `.jar`.

### 1. Bump the version
- Update `mod_version` in `gradle.properties` using semantic versioning:
  - **Patch** (`1.0.1` → `1.0.2`): bug fixes
  - **Minor** (`1.0.x` → `1.1.0`): new features, backwards compatible
  - **Major** (`1.x.x` → `2.0.0`): breaking changes
- Add an entry to `CHANGELOG.md` for the new version describing the changes.

### 2. Build the jar
```bash
./gradlew clean build
```
The output jar is `build/libs/IngãoCrafts-<version>.jar`. The build must succeed before continuing.

### 3. Commit to version control
```bash
git add -A
git commit -m "v<version>: <short summary of changes>"
git tag v<version>
git push origin HEAD --tags
```
- Never commit `build/` or other generated files; the jar belongs in the release, not in the repo.
- Tags always use the format `v<version>` (e.g. `v1.0.2`) and must match `mod_version`.

### 4. Publish the GitHub Release with the jar
Always attach the jar to the release:
```bash
gh release create v<version> "build/libs/IngãoCrafts-<version>.jar" \
  --title "v<version>" \
  --notes "<changelog entry for this version>"
```
If the release already exists (e.g. created by the GitHub Actions workflow), make sure the jar is attached:
```bash
gh release upload v<version> "build/libs/IngãoCrafts-<version>.jar" --clobber
```

### 5. Verify
```bash
gh release view v<version>
```
Confirm the `.jar` is listed under assets before reporting the task as done.

## Rules
- Never finish a code change without a new version, commit, tag, and release with the jar.
- Never reuse or move an existing tag; bump the version instead.
- If a push or release fails, report it to the user with the exact commands left to run.
