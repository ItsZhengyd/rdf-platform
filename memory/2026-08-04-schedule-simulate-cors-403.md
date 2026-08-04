# DEBUG REPORT：生成排程草案返回 403

- **日期**：2026-08-04
- **症状**：从 `http://localhost:15173` 点击“生成排程草案”时，`POST /api/schedule-plans/simulate` 返回 403；读取项目、任务和人员的 GET 请求正常。
- **根因**：Web Nginx 使用 `$host` 转发 Host，丢失了浏览器来源中的 `:15173` 端口。Spring 收到 `Origin: http://localhost:15173`，但服务端 Host 变成 `localhost`，于是把同源 POST 误判为跨域；硬编码 CORS 列表仅包含 `http://localhost:5173`，最终返回 `Invalid CORS request`。
- **修复**：Nginx 改为使用 `$http_host`，保留原始 Host 和端口，使代理后的请求继续保持同源语义。
- **证据**：修复前，带 `Origin: http://localhost:15173` 的代理请求稳定返回 403；修复后，同一 Origin、同一 URL 和同一请求体返回 200，并成功生成 DRAFT 排程。
- **回归测试**：`scripts/test-nginx-proxy.sh` 检查代理必须使用 `$http_host` 且禁止退回 `$host`；CI Web job 会执行该测试。
- **全量门禁**：Web lint、2 个 Vitest、生产构建、Java 25 Gradle 测试、Python 3.13 pytest/Ruff 和 Compose 配置检查均通过。
- **相关说明**：经反向代理暴露在非默认端口时，必须保留原始 Host（或完整配置可信转发头）；不能依赖单一开发端口的 CORS 白名单掩盖代理语义错误。
- **状态**：DONE
