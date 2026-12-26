#!/usr/bin/env bash
set -euo pipefail

# BandLyric fixed signing keystore generator (local only, does NOT upload anything).
# Outputs files into ./keys/ (already excluded by .gitignore).

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
OUT_DIR="${OUT_DIR:-${REPO_ROOT}/keys}"
ALIAS="${ALIAS:-bandlyric}"
VALIDITY_DAYS="${VALIDITY_DAYS:-10000}"
DNAME="${DNAME:-CN=BandLyric, OU=Dev, O=BandLyric, C=CN}"

KS_FILE="${OUT_DIR}/bandlyric-release.jks"
B64_FILE="${OUT_DIR}/bandlyric-release.jks.b64"
FP_FILE="${OUT_DIR}/bandlyric-fingerprints.txt"

if ! command -v keytool >/dev/null 2>&1; then
  echo "错误：未找到 keytool，请先安装 JDK 并确保 keytool 在 PATH 中。" >&2
  exit 1
fi

if ! command -v base64 >/dev/null 2>&1; then
  echo "错误：未找到 base64 命令。" >&2
  exit 1
fi

mkdir -p "${OUT_DIR}"

if [ -f "${KS_FILE}" ]; then
  read -r -p "检测到已存在 ${KS_FILE}，是否覆盖？(y/N): " OVERWRITE
  case "${OVERWRITE}" in
    y|Y|yes|YES)
      rm -f "${KS_FILE}" "${B64_FILE}" "${FP_FILE}"
      ;;
    *)
      echo "已取消生成，保留原有密钥文件。"
      exit 0
      ;;
  esac
fi

echo "=== BandLyric 固定签名密钥生成（仅本地生成，不上传）==="
echo "输出目录: ${OUT_DIR}"
echo "别名 (Alias): ${ALIAS}"
echo "有效期: ${VALIDITY_DAYS} 天"
echo

read -r -s -p "请输入密钥库密码（至少 6 位，storepass 与 keypass 保持一致）: " KS_PASS
echo
if [ "${#KS_PASS}" -lt 6 ]; then
  echo "错误：密码长度至少需要 6 位。" >&2
  exit 1
fi

read -r -s -p "请再次输入密码确认: " KS_PASS_CONFIRM
echo
if [ "${KS_PASS}" != "${KS_PASS_CONFIRM}" ]; then
  echo "错误：两次输入的密码不一致。" >&2
  exit 1
fi

# Generate JKS keystore (RSA 2048)
keytool -genkeypair \
  -keystore "${KS_FILE}" \
  -storetype JKS \
  -alias "${ALIAS}" \
  -keyalg RSA \
  -keysize 2048 \
  -validity "${VALIDITY_DAYS}" \
  -dname "${DNAME}" \
  -storepass "${KS_PASS}" \
  -keypass "${KS_PASS}"

# Export single-line Base64 for GitHub Secret BANDLYRIC_KS_B64
base64 < "${KS_FILE}" | tr -d '\r\n' > "${B64_FILE}"

# Export certificate fingerprints for reference
keytool -list -v -keystore "${KS_FILE}" -alias "${ALIAS}" -storepass "${KS_PASS}" \
  | grep -E 'Owner:|SHA1:|SHA256:' \
  | sed 's/^[[:space:]]*//' > "${FP_FILE}"

chmod 600 "${KS_FILE}" "${B64_FILE}" 2>/dev/null || true

# Clear password variables from current shell memory
unset KS_PASS KS_PASS_CONFIRM

echo
echo "生成完成（未执行任何上传）："
echo "  1. 密钥文件: ${KS_FILE}"
echo "  2. Base64:   ${B64_FILE}"
echo "  3. 证书指纹: ${FP_FILE}"
echo
cat "${FP_FILE}"
echo
echo "后续请手动打开 GitHub 仓库 Settings -> Secrets and variables -> Actions，添加以下 Secrets："
echo "  - BANDLYRIC_KS_B64   = ${B64_FILE} 的完整内容"
echo "  - BANDLYRIC_KS_PASS  = 你刚刚输入的密码"
echo "  - BANDLYRIC_KS_ALIAS = ${ALIAS}"
echo
echo "提示：请妥善离线备份 ${KS_FILE} 和密码，不要提交到 Git 仓库。"
