#!/usr/bin/env bash
# Generates (if needed) an Android upload keystore outside the repository and
# securely uploads the required signing secrets to GitHub Actions via `gh`.
#
# Usage:
#   ./scripts/setup-github-secrets.sh [owner/repo] [path/to/my-upload-key.jks]
#
# Requirements:
#   - keytool (included with JDK 21)
#   - gh (GitHub CLI), authenticated via `gh auth login`

set -euo pipefail

REPO="${1:-}"
DEFAULT_KEYSTORE="${HOME}/.android-signing/relay-upload-key.jks"
KEYSTORE_PATH="${2:-$DEFAULT_KEYSTORE}"
KEY_ALIAS="upload"

if ! command -v keytool >/dev/null 2>&1; then
  echo "Error: 'keytool' not found. Install JDK 21 and ensure keytool is on PATH." >&2
  exit 1
fi

if ! command -v gh >/dev/null 2>&1; then
  echo "Error: 'gh' (GitHub CLI) not found. Install from https://cli.github.com/." >&2
  exit 1
fi

if ! gh auth status >/dev/null 2>&1; then
  if [ "${CODESPACES:-false}" = "true" ]; then
    echo "Error: Codespaces needs your GitHub account token to manage repository secrets." >&2
    echo "Run: unset GITHUB_TOKEN && gh auth login" >&2
  else
    echo "Error: GitHub CLI is not authenticated. Run 'gh auth login' first." >&2
  fi
  exit 1
fi

REPO_ARGS=()
if [ -n "$REPO" ]; then
  REPO_ARGS=(--repo "$REPO")
else
  REPO="$(gh repo view --json nameWithOwner -q .nameWithOwner 2>/dev/null || true)"
  if [ -z "$REPO" ]; then
    read -rp "Enter target GitHub repository (owner/repo): " REPO
    if [ -z "$REPO" ]; then
      echo "Error: Repository name is required." >&2
      exit 1
    fi
    REPO_ARGS=(--repo "$REPO")
  fi
fi

echo "Target repository: ${REPO}"
echo "Keystore path:     ${KEYSTORE_PATH}"
echo "Key alias:         ${KEY_ALIAS} (required by app/build.gradle.kts)"
echo

# Warn if the user pointed inside the current Git working tree
REPO_ROOT="$(git rev-parse --show-toplevel 2>/dev/null || pwd)"
ABS_KS_DIR="$(mkdir -p "$(dirname "$KEYSTORE_PATH")" && cd "$(dirname "$KEYSTORE_PATH")" && pwd)"
if [[ "${ABS_KS_DIR}" == "${REPO_ROOT}"* ]]; then
  echo "Warning: '${KEYSTORE_PATH}' is inside the repository directory."
  echo "Store your upload keystore outside the repo so it is never committed."
  read -rp "Continue anyway? (y/N): " CONTINUE_IN_REPO
  if [[ ! "${CONTINUE_IN_REPO}" =~ ^[Yy]$ ]]; then
    exit 1
  fi
fi

if [ ! -f "$KEYSTORE_PATH" ]; then
  echo "Keystore not found at ${KEYSTORE_PATH}."
  read -rp "Generate a new RSA-2048 upload keystore with alias '${KEY_ALIAS}'? (y/N): " CREATE_KS
  if [[ ! "${CREATE_KS}" =~ ^[Yy]$ ]]; then
    echo "Aborted. Re-run with an existing keystore path as the 2nd argument."
    exit 1
  fi
  chmod 700 "$(dirname "$KEYSTORE_PATH")"
  read -rsp "Enter new keystore password (min 6 chars): " STORE_PASSWORD
  echo
  read -rsp "Confirm keystore password: " STORE_PASSWORD_CONFIRM
  echo
  if [ "${#STORE_PASSWORD}" -lt 6 ] || [ "$STORE_PASSWORD" != "$STORE_PASSWORD_CONFIRM" ]; then
    echo "Error: Passwords do not match or are shorter than 6 characters." >&2
    exit 1
  fi
  read -rsp "Enter new key password (press Enter to reuse keystore password): " KEY_PASSWORD
  echo
  if [ -z "$KEY_PASSWORD" ]; then
    KEY_PASSWORD="$STORE_PASSWORD"
  fi
  read -rp "Certificate Common Name (CN) [Relay]: " CERT_CN
  CERT_CN="${CERT_CN:-Relay}"

  keytool -genkeypair -v \
    -keystore "$KEYSTORE_PATH" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass "$STORE_PASSWORD" \
    -keypass "$KEY_PASSWORD" \
    -dname "CN=${CERT_CN}"
  chmod 600 "$KEYSTORE_PATH"
  echo "Created upload keystore at ${KEYSTORE_PATH}."
  if [ "${CODESPACES:-false}" = "true" ]; then
    echo "IMPORTANT (Codespaces): Download ${KEYSTORE_PATH} to your computer and save both passwords offline BEFORE deleting this Codespace!"
  else
    echo "IMPORTANT: Back up this file and both passwords offline. If lost, you cannot update installed APKs."
  fi
  echo
else
  read -rsp "Enter keystore password for ${KEYSTORE_PATH}: " STORE_PASSWORD
  echo
  read -rsp "Enter key password for alias '${KEY_ALIAS}' (press Enter if same as keystore): " KEY_PASSWORD
  echo
  if [ -z "$KEY_PASSWORD" ]; then
    KEY_PASSWORD="$STORE_PASSWORD"
  fi
fi

# Verify keystore opens and contains alias 'upload'
if ! keytool -list -keystore "$KEYSTORE_PATH" -alias "$KEY_ALIAS" -storepass "$STORE_PASSWORD" >/dev/null 2>&1; then
  echo "Error: Failed to verify alias '${KEY_ALIAS}' in ${KEYSTORE_PATH}. Check password and alias." >&2
  exit 1
fi

# Portable single-line Base64 encoding (Linux GNU base64 and macOS BSD base64)
if base64 --help 2>&1 | grep -q -- '-w'; then
  KEYSTORE_B64="$(base64 -w 0 "$KEYSTORE_PATH")"
else
  KEYSTORE_B64="$(base64 -i "$KEYSTORE_PATH" | tr -d '\r\n')"
fi

echo "Uploading secrets to ${REPO} via stdin (values are never logged)..."
if ! printf '%s' "$KEYSTORE_B64" | gh secret set ANDROID_KEYSTORE_BASE64 "${REPO_ARGS[@]}"; then
  if [ "${CODESPACES:-false}" = "true" ]; then
    echo "Hint: In Codespaces, the default GITHUB_TOKEN cannot modify Actions secrets." >&2
    echo "Run: unset GITHUB_TOKEN && gh auth login" >&2
    echo "Then re-run this script with the existing keystore: ./scripts/setup-github-secrets.sh \"${REPO}\" \"${KEYSTORE_PATH}\"" >&2
  fi
  unset KEYSTORE_B64 STORE_PASSWORD STORE_PASSWORD_CONFIRM KEY_PASSWORD
  exit 1
fi
printf '%s' "$STORE_PASSWORD" | gh secret set ANDROID_STORE_PASSWORD  "${REPO_ARGS[@]}"
printf '%s' "$KEY_PASSWORD"   | gh secret set ANDROID_KEY_PASSWORD    "${REPO_ARGS[@]}"
printf '%s' "$KEY_ALIAS"      | gh secret set ANDROID_KEY_ALIAS       "${REPO_ARGS[@]}"

unset KEYSTORE_B64 STORE_PASSWORD STORE_PASSWORD_CONFIRM KEY_PASSWORD

echo
echo "Done! Configured GitHub Actions secrets for ${REPO}:"
gh secret list "${REPO_ARGS[@]}"
