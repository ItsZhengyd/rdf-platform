#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG_FILE="${SCRIPT_DIR}/../infrastructure/nginx/default.conf"

if ! grep -Fq 'proxy_set_header Host $http_host;' "${CONFIG_FILE}"; then
    echo 'Nginx 必须保留浏览器原始 Host（含端口），否则同源 POST 会被 Spring CORS 拒绝。' >&2
    exit 1
fi

if grep -Fq 'proxy_set_header Host $host;' "${CONFIG_FILE}"; then
    echo '禁止使用不含端口的 $host 转发 Host。' >&2
    exit 1
fi
