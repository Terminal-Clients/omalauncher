# Keeping the fork close to upstream

The fork is meant to stay a thin layer over `SimonSchubert/omalauncher`: rebase instead of merging, so the
history stays upstream + our commits.

## One-time setup

```sh
git remote add upstream https://github.com/SimonSchubert/omalauncher.git
```

## Syncing

```sh
git fetch upstream
git rebase upstream/main        # our commits go on top, one by one
./gradlew :app:assembleQuestDebug :owl:test
```

If a commit conflicts, resolve it in the upstream file's style and keep our change minimal.

## What belongs in the fork

- The `quest` flavor and its manifest, plus platform guards that would also help upstream (`context.declares`,
  `hasSystemFeature`, the touchless key focus in `KeyFocus.kt`).
- Everything else should be sent upstream as a pull request when it is generally useful; the fork keeps only
  what the headset needs and upstream would not take.

## Checking where we are

```sh
git log --oneline upstream/main..HEAD     # our commits
git merge-base HEAD upstream/main        # the upstream commit we are based on
```