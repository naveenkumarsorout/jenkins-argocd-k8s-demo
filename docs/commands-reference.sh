#!/bin/bash
# =============================================================================
# CI/CD Project — Full Command Reference
# Project: jenkins-argocd-k8s-demo
# Author:  Naveen Kumar Sorout
# Purpose: Every shell command used to build, organise, and push this project,
#          with an explanation of what each one does and why it was needed.
# =============================================================================


# =============================================================================
# SECTION 1 — CREATE THE FULL DIRECTORY STRUCTURE
# =============================================================================

# mkdir -p creates every folder in the path in one shot.
# Without -p, you would need to create each parent folder separately.
# We create all source, resource, test, helm template, argocd, jenkins,
# and docs folders in a single command block.

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/services/dealer-service/src/main/java/com/demo/dealer/{controller,service,repository,model,config}
# {controller,service,...} is bash brace expansion — creates all 5 sub-folders in one line

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/services/dealer-service/src/main/resources
# Holds application.properties for Spring Boot configuration

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/services/dealer-service/src/test/java/com/demo/dealer
# Holds unit, slice, and integration test classes for dealer-service

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/services/inventory-service/src/main/java/com/demo/inventory/{controller,service,repository,model,config}
# Same structure for inventory-service

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/services/inventory-service/src/main/resources
mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/services/inventory-service/src/test/java/com/demo/inventory

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/helm/dealer-service/templates
# Helm chart templates folder — Deployment, Service, Ingress, HPA, ConfigMap go here

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/helm/inventory-service/templates

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/argocd
# Holds all 6 ArgoCD Application manifests (2 services × 3 environments)

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/jenkins/shared-library/vars
# Jenkins shared library — reusable Groovy pipeline steps (dockerBuildPush, sonarAnalysis, etc.)

mkdir -p /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/docs
# Project documentation — architecture decisions, command references


# =============================================================================
# SECTION 2 — VERIFY THE STRUCTURE WAS CREATED CORRECTLY
# =============================================================================

ls /Users/naveensorout/Downloads/jenkins-argocd-k8s-demo/
# Lists the top-level folders to confirm everything was created.
# Used to check the directory exists and is not empty before writing files.


# =============================================================================
# SECTION 3 — INITIALISE THE GIT REPOSITORY
# =============================================================================

git init
# Turns the project folder into a Git repository.
# Creates a hidden .git folder that tracks all changes going forward.
# Must be run once at the start before any git add / commit / push commands.


# =============================================================================
# SECTION 4 — STAGE ALL FILES FOR THE FIRST COMMIT
# =============================================================================

git add .
# Stages every file in the current directory and all sub-folders.
# "Staging" means marking files to be included in the next commit.
# The dot (.) means "everything from here downward".
# At this point we want ALL project files included — source code, Helm charts,
# Jenkinsfiles, ArgoCD manifests, README, and docs.


# =============================================================================
# SECTION 5 — CREATE THE FIRST COMMIT
# =============================================================================

git commit -m "feat: initial CI/CD platform setup — Jenkins + ArgoCD + Kubernetes"
# Takes everything that was staged (git add) and saves it as a snapshot in Git history.
# -m lets you write the commit message inline.
# The message follows Conventional Commits format:
#   feat:  = a new feature or new project
#   fix:   = a bug fix
#   chore: = housekeeping (no production code change)
#   docs:  = documentation only
#   ci:    = CI/CD pipeline changes
# Good commit messages explain WHAT changed and WHY, not HOW.


# =============================================================================
# SECTION 6 — RENAME THE DEFAULT BRANCH TO main
# =============================================================================

git branch -M main
# Renames the current branch to "main".
# Older versions of Git default to naming the first branch "master".
# GitHub now uses "main" as the default, so this keeps them in sync.
# -M forces the rename even if a branch called "main" already exists.


# =============================================================================
# SECTION 7 — REMOVE BUILD ARTIFACTS ACCIDENTALLY COMMITTED
# =============================================================================

# After the first commit, we noticed that compiled .class files from the
# target/ folder and .vscode/ IDE settings were tracked by Git.
# These should never be in version control — they are generated files,
# not source code. We need to untrack them without deleting them from disk.

git rm -r --cached target/
# --cached means "remove from Git tracking only, keep the file on disk".
# Without --cached, git rm would delete the files entirely.
# -r means recursive — removes the folder and everything inside it.

git rm -r --cached .vscode/
# Same reason — IDE configuration files are personal to each developer's
# machine and should not be committed to a shared repository.


# =============================================================================
# SECTION 8 — CREATE AND COMMIT THE .gitignore FILE
# =============================================================================

# .gitignore tells Git which files and folders to always ignore.
# After writing the .gitignore file manually, we stage and commit it.

git add .gitignore
# Stages only the .gitignore file — we don't want to re-stage the build
# artifacts we just untracked.

git commit -m "chore: add .gitignore, remove build artifacts and IDE files from tracking"
# Saves the .gitignore and the untracking of target/ and .vscode/ as one commit.
# "chore" prefix because this is housekeeping, not a feature or bug fix.


# =============================================================================
# SECTION 9 — VERIFY NO PLACEHOLDER TEXT REMAINS (macOS syntax)
# =============================================================================

# Every file was written with "yourorg" as a placeholder for the GitHub
# username. Before pushing, we replace it with the real username.

# macOS version (uses -i '' because BSD sed requires an empty string argument):
find . -type f \
  ! -path './.git/*' \
  ! -path './target/*' \
  -exec grep -l 'yourorg' {} \; \
  | xargs sed -i '' 's/yourorg/naveenkumarsorout/g'
# find . -type f           → find all files (not folders) starting from current directory
# ! -path './.git/*'       → skip the hidden .git folder (Git internals)
# ! -path './target/*'     → skip Maven build output
# -exec grep -l 'yourorg'  → only return files that actually contain "yourorg"
# xargs sed -i ''          → for each matching file, do an in-place replace
# 's/yourorg/naveenkumarsorout/g' → replace ALL occurrences (g = global) on every line

# Linux version (sed -i does not need the empty string):
# find . -type f ! -path './.git/*' ! -path './target/*' \
#   -exec grep -l 'yourorg' {} \; \
#   | xargs sed -i 's/yourorg/naveenkumarsorout/g'

# Verify nothing was missed:
grep -r 'yourorg' . --exclude-dir='.git' --exclude-dir='target'
# -r = recursive search through all sub-folders
# --exclude-dir = skip these folders entirely
# If this prints nothing, the replacement was complete. If it prints lines,
# those files still have the placeholder and need to be fixed.


# =============================================================================
# SECTION 10 — STAGE AND COMMIT THE USERNAME REPLACEMENT
# =============================================================================

git add -A
# Stages ALL changes — modified files, new files, and deleted files.
# Unlike "git add .", this also picks up files that were deleted.
# We use -A here because the sed replacement touched many files across
# multiple directories at once.

git commit -m "chore: replace placeholder org with naveenkumarsorout throughout"
# Saves the username replacement as its own commit.
# Keeping this separate from the initial commit means the history is clean:
# anyone reading git log can see exactly what changed and when.


# =============================================================================
# SECTION 11 — CONNECT THE LOCAL REPO TO GITHUB (add remote)
# =============================================================================

git remote add origin https://github.com/naveenkumarsorout/jenkins-argocd-k8s-demo.git
# "remote" is a named reference to an external repository (GitHub in this case).
# "origin" is the conventional name for the primary remote — you can name it
# anything but "origin" is the universal standard everyone expects.
# This command just saves the URL — it does not push or pull anything yet.

git remote -v
# Lists all configured remotes and their URLs.
# -v = verbose (shows both fetch and push URLs).
# Used to verify the remote was added correctly before attempting a push.


# =============================================================================
# SECTION 12 — VERIFY GITHUB TOKEN SCOPES BEFORE PUSHING
# =============================================================================

# A GitHub Personal Access Token (PAT) must have "repo" scope to push code.
# We used the GitHub API to check the token's permissions before trying to push.

curl -sI \
  -H "Authorization: token <YOUR_GITHUB_PAT>" \
  "https://api.github.com/user" \
  | grep -i "x-oauth-scopes"
# curl = command-line HTTP client
# -s   = silent mode (no progress bar)
# -I   = fetch headers only (we only need the response headers, not the body)
# -H   = add a custom header (the Authorization header carries the token)
# grep -i "x-oauth-scopes" = extract the line that lists the token's permissions
# If the output shows "x-oauth-scopes: repo" the token can push to repos.
# If it shows "x-oauth-scopes:" with nothing after it, the token has no permissions.

# We also listed repos to confirm the target repo existed:
curl -s \
  -H "Authorization: token <YOUR_GITHUB_PAT>" \
  "https://api.github.com/user/repos" \
  | python3 -c "import sys,json; [print(r['full_name']) for r in json.load(sys.stdin)]"
# Fetches the authenticated user's repository list as JSON.
# python3 -c pipes the JSON through a one-liner that prints just the full_name field.
# Used to confirm "naveenkumarsorout/jenkins-argocd-k8s-demo" existed on GitHub
# before attempting the push.


# =============================================================================
# SECTION 13 — PUSH TO GITHUB WITH AUTHENTICATION
# =============================================================================

# Embed the token directly in the remote URL for a one-time authenticated push:
git remote set-url origin https://naveenkumarsorout:<YOUR_GITHUB_PAT>@github.com/naveenkumarsorout/jenkins-argocd-k8s-demo.git
# set-url changes the URL of an existing remote without removing and re-adding it.
# Embedding credentials in the URL is acceptable for a one-time push but the
# token must be removed from the URL immediately after (see section 14).

git push -u origin main
# Pushes the local "main" branch to the "origin" remote.
# -u sets the upstream tracking relationship so that future "git push" and
#    "git pull" commands (without arguments) know which branch to use.
# "origin main" = push to the remote named "origin", branch named "main".
# First push creates the branch on GitHub; subsequent pushes just update it.


# =============================================================================
# SECTION 14 — REMOVE THE TOKEN FROM THE REMOTE URL (security hygiene)
# =============================================================================

git remote set-url origin https://github.com/naveenkumarsorout/jenkins-argocd-k8s-demo.git
# After pushing, immediately reset the remote URL to the clean HTTPS form.
# This removes the token from .git/config so it is not stored in plain text
# on disk or accidentally committed/leaked in future operations.
# Always do this after any authenticated push using a token in the URL.

git remote -v
# Final check — confirms the remote URL no longer contains the token.
# Expected output:
#   origin  https://github.com/naveenkumarsorout/jenkins-argocd-k8s-demo.git (fetch)
#   origin  https://github.com/naveenkumarsorout/jenkins-argocd-k8s-demo.git (push)


# =============================================================================
# SECTION 15 — USEFUL DAY-TO-DAY GIT COMMANDS (for future use on this project)
# =============================================================================

# Check what has changed since the last commit:
git status
# Shows which files are modified, staged, or untracked.
# Run this before every commit to make sure you're committing the right things.

# See the full commit history:
git log --oneline
# --oneline = one line per commit (short SHA + message). Clean and readable.
# Full log (with author, date, full message): git log

# See what changed in a specific file across commits:
git log --oneline helm/dealer-service/values-prod.yaml
# Useful when you need to find which commit last changed the image tag in prod.
# This is the first step in any rollback — find the commit to revert.

# See the diff of what you've changed but not yet staged:
git diff
# Shows line-by-line changes in working files vs the last commit.

# See the diff of what is staged and ready to commit:
git diff --staged

# Undo a bad commit by creating a new reverse commit (safe — preserves history):
git revert <commit-hash> --no-edit
# --no-edit skips opening the editor for the revert commit message.
# The preferred rollback method — never rewrites history.

# Push after additional commits (upstream is already set from the first push):
git push

# Pull latest changes from GitHub (e.g. after ArgoCD or Jenkins commits):
git pull origin main

# Create and switch to a new feature branch:
git checkout -b feature/add-new-endpoint
# -b creates the branch and switches to it in one step.

# Push a feature branch to GitHub:
git push -u origin feature/add-new-endpoint

# Merge a feature branch into main (after review):
git checkout main
git merge feature/add-new-endpoint --no-ff
# --no-ff creates a merge commit even if a fast-forward is possible.
# This preserves the branch history in git log.


# =============================================================================
# SECTION 16 — HELM VALIDATION COMMANDS (run locally before pushing)
# =============================================================================

# Lint a chart — checks for syntax errors and best-practice violations:
helm lint helm/dealer-service
helm lint helm/inventory-service
# If this reports errors, ArgoCD will fail to sync. Fix before pushing.

# Dry-run render — see the full Kubernetes YAML that Helm would apply:
helm template dealer-service-dev helm/dealer-service \
  -f helm/dealer-service/values.yaml \
  -f helm/dealer-service/values-dev.yaml \
  --namespace ms-dev
# Useful to verify the image tag, replica count, and resource limits
# are correct before committing a values file change.

# Render for prod:
helm template dealer-service-prod helm/dealer-service \
  -f helm/dealer-service/values.yaml \
  -f helm/dealer-service/values-prod.yaml \
  --namespace ms-prod


# =============================================================================
# SECTION 17 — SUMMARY OF ALL COMMITS MADE IN THIS SESSION
# =============================================================================

# Commit 1: feat: initial CI/CD platform setup — Jenkins + ArgoCD + Kubernetes
#   → All source code, Helm charts, Jenkinsfiles, ArgoCD manifests, README, docs

# Commit 2: chore: add .gitignore, remove build artifacts and IDE files from tracking
#   → Added .gitignore, untracked target/ and .vscode/ directories

# Commit 3: docs: expand README with complete end-to-end deployment guide
#   → Full 18-section README rewrite covering every deployment step

# Commit 4: chore: replace placeholder org with naveenkumarsorout throughout
#   → Replaced "yourorg" with "naveenkumarsorout" in all files

# View all commits:
# git log --oneline
