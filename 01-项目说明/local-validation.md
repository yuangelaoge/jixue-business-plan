# 本地真实后端验证

使用持久化 PostgreSQL 与 Redis，不使用 H2、演示账号、预填业务结果或模型替身。

```bash
python3 scripts/local/runtime.py start
python3 scripts/local/verify-workflow.py
python3 scripts/local/runtime.py restart --skip-build
python3 scripts/local/verify-workflow.py --persistence-check --report output/local-runtime/persistence-report.json
```

前端在 `frontend/` 运行 `npm run dev -- --host 127.0.0.1`，通过 `/api` 访问本地 8080 后端。数据库和 Redis 只绑定本机 54329、56379。`runtime.py stop` 只停止后端，数据卷保留；`status` 检查状态。

首次启动生成随机本地管理员密码、数据库密码和 JWT 密钥，保存在忽略目录 `output/local-runtime/credentials.json`（600 权限）。后续复用这些配置，不输出密码。模型配置由已有 `backend/.env.local` 加载；缺失时明确返回错误。不要把私有文件提交 Git。

`verify-workflow.py` 通过真实接口创建标明“流程验证”的教师、学生、课程和作业，覆盖并发开始、陈旧保存、跨账号访问、提交与分析、冻结证据、退回修改、通过及重新打开。账号不是生产演示账号，接口响应不是固定数据。脚本会创建新记录而非清空库；报告只包含检查结果和资源 ID，私有账号状态另存 600 文件。

## 模型与故障

```bash
# 调用实际已配置模型；不可用就记录失败，绝不替换返回内容。
python3 scripts/local/verify-models.py live --report output/local-runtime/model-live-report.json

# 真实缺失配置故障：仅启动进程覆盖为空，不修改原 env。
python3 scripts/local/runtime.py restart --skip-build --without-ai
python3 scripts/local/verify-models.py unavailable --report output/local-runtime/model-unavailable-report.json

# 恢复原配置，教师发起重试；只有上游真实可用才可通过此项。
python3 scripts/local/runtime.py restart --skip-build
python3 scripts/local/verify-models.py recover --report output/local-runtime/model-recovery-report.json
```

模型测试有真实调用及其正常费用，不会构造模型结论。若模型未判出符合规则的风格风险，则补充问题场景标记为未触发，不能声称验证了问题创建。风格风险触发后的说明题由业务规则创建，不是模型编造的验收结果。缺失凭据、401、502等结果要分别保留，业务通路通过不能替代模型成功。

验证脚本支持 `--base-url`、`--credentials`、`--state`、`--report`。服务器验证由授权的部署对话执行，避免把线上测试误写到其他环境；仅使用专门创建的测试课程，不修改真实学生成绩。

内部 `STYLE_JUDGE` 的主/备上游失败时，允许使用已有真实教师模型严格 JSON 回退；每次尝试均记真实 provider/model/status。学生写作不共享这个回退。活跃学生 AI 调用会阻止提交，5 分钟绝对超时后转失败，晚到回调不能重新写入已提交证据。
