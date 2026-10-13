# 第 1/5 轮服务器部署验收

完成时间：2026-10-11T01:24:54（北京时间）。结论：部署和本轮业务回归通过，学生生成存在现有上游限制；本轮未发现需要修复的部署或 11 项流程缺陷。不能称为所有 AI 功能通过。

## 发布与备份

- 完整提交：`9e765321ffb0d15ef72759909543be794f09ae6e`，构建前后工作区干净；没有推送 Gitee 或修改共享源码。
- 发布包 SHA-256：`decbf36ed58f20751972f642e733c8bb75708bf2c30368ef002c36a3ca2e6116`，70,194,206 字节；构建目标 Java 17，包内 git_dirty=0。
- 服务器发布目录：`/srv/jixue/releases/20261010T171601Z-21447-3338/release`。本地构建和安装均退出 0，实际运行 JAR 与发布包一致。
- 迁移前备份：`/srv/jixue/backups/reliability-round-1-9e765321/database.dump` 与 `runtime.tar.gz`，均 600；数据库 custom dump 经 pg_restore 列表检查，并下载本机 `database-before.dump` 校验一致。运行文件备份包含旧 JAR、静态文件、私有配置、systemd/Nginx 配置与数据目录。
- 私有 env 与迁移前备份逐字节一致，数据库和 Admin 保留；没有故障注入、充值、新建云资源或新增付费服务。

## 实际验收

| 项目 | 结果 | 证据文件 |
|---|---|---|
| 公网首页及全部 72 个前端文件 | 全部 200，与发布包内容一致 | public-check.json |
| login / auth/me / 管理员用户与课程读取 | 全部 HTTP 200、业务码 0 | public-check.json |
| PostgreSQL 增量迁移 | V1–V7 全部 success，V5–V7 新迁移成功；review_log.decision=VARCHAR(32)，租约列和历史表存在 | migration-report.json |
| 真实流程回归 | 11/11，通过真实账号和专用测试课程运行 | workflow-report.json |
| 后端重启持久化 | PID 改变，学生账号、正文和修订轮次保留 | restart.log、persistence-report.json |
| 重启后公网及管理员再检查 | 5/5 通过 | post-restart-smoke-report.json |
| systemd / Nginx / 资源 | 四项服务 active+enabled，nginx -t 成功；约 978MB 可用内存、4GB swap、系统盘剩余 29GB | services-and-resources.txt |

11 项流程包括并发开始、陈旧保存、伪造来源、跨账号权限、提交与分析、冻结证据及任务规则、退回重提、教师最终决定、重新审核和重新开放。仅创建专用测试课程及 4 个验证账号，没有修改其他学生成绩；账号状态和密码保存在 600 私有文件中。

## 真实模型结果与限制

- 教师 SSE 成功：调用 1 返回 123 字符，调用 6 返回 48 字符，均有 meta/token/done，无 error。
- 内部 STYLE_JUDGE：调用 3（deepseek）FAILED、调用 4（siliconflow）FAILED、调用 5（xfyun-maas / xop3qwen32b）DONE；教师实际返回 JSON 对象，提交 3 分析为 DONE / UNDER_REVIEW。每次尝试记录独立调用 ID，没有 mock 或本地降级。
- 学生生成失败：调用 2、7 均 FAILED。补充实测 `POST /api/v1/student/ai/generate` 返回 HTTP 200 的 SSE，先主路由后备路由，最终 error 业务码 **1302**，0 字符输出，无 done。服务器主通道日志为 Unauthorized（401）；备通道仅保留 WebClientResponseException，不能从脱敏日志确定其线上 HTTP 状态。开发方本地报告过 502，此处不把它当成线上实测状态。
- `verify-models.py teacher` 退出 0；`live` 完整执行学生生成、风格分析及教师 SSE 后，因学生生成失败退出 1。分析与教师成功必须和学生失败分别解释。
- 本次真实模型没有产生符合规则的风格风险，因此未触发补充问题；线上未验证补充问题回答分支，也未构造风险结果。相关事务回归由开发方本地提供。
- 没有替换 API key、修改模型路由、清空线上配置或自行启动下一轮部署。

证据：model-teacher-report.json、model-live-report.json、model-calls.json、style-structured-result.json、student-diagnostic.json、sanitized-backend-events.json。证据仅记录状态、模型、调用 ID 和脱敏错误类型，不包含私钥、密码、签名 URL 或生成正文。

## 交接

网站：http://42.121.118.102/。本目录 `credentials.json`、`workflow-state.json` 为 600 私有文件，包含管理员或专用测试账号凭据，仅按任务需要读取。部署方法仍见仓库 docs/deployment.md。等待开发方评估外部限制或明确下一提交，不自动重复部署。

