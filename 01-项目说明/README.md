# 迹学

面向课程作业的课程管理、写作提交、过程留痕、教师评阅与风险复核系统。

- 前端：React 18、TypeScript、Vite、Ant Design 5、Tiptap
- 后端：Spring Boot 3、Java 17、PostgreSQL、Redis、Flyway
- 源码仓库：https://gitee.com/YiWeiSuoRu/xueji.git
- 服务器部署：Ubuntu / Debian、Nginx、systemd

## 一份私有配置

真实凭据统一放在 `backend/.env.local`，该文件已被 Git 忽略。首次配置可复制模板：

```bash
cp backend/.env.example backend/.env.local
chmod 600 backend/.env.local
```

只在这一份文件中填写 AI 上游凭据。数据库密码、JWT 密钥和初始管理员密码可留空，由服务器部署脚本首次随机生成并保存。模板中的端点和模型已有默认值。

后端从 `backend` 目录运行时自动读取 `.env.local`，从仓库根目录运行时自动读取 `backend/.env.local`。也可通过 `JIXUE_ENV_FILE` 指定文件。真实环境变量与 JVM 属性优先；值不执行 shell 展开。

不要把真实配置、访问令牌或密码提交到仓库。只有使用占位值的 `.env.example` 可以提交。已经公开的有效凭据需要在对应平台撤销或更换；移到私有文件不会撤销旧凭据。

前端 `VITE_*` 会进入浏览器构建产物，只用于公开配置，不存储密钥或管理员密码。

## 本地开发

默认使用真实后端与持久化 PostgreSQL、Redis，在仓库根目录运行：

```bash
python3 scripts/local/runtime.py start
python3 scripts/local/verify-workflow.py
```

另一个终端启动前端：

```bash
cd frontend
npm ci
npm run dev -- --host 127.0.0.1
```

前端 `5173` 通过 `/api` 访问后端 `8080`。本地管理员配置保存在忽略目录 `output/local-runtime/credentials.json`，验证账号通过真实接口创建，不提供固定演示账号。模型未配置或上游不可用时明确失败，不使用假结果。

完整操作和模型故障验证见 [本地真实验证](docs/local-validation.md)，分析状态与重试说明见 [分析恢复机制](docs/analysis-recovery.md)。Windows 旧 `start.bat` 的 H2 模式只适合临时开发，不能用于本次持久化与迁移验收；使用 `start.bat pg` 或上述 Docker 环境。

## Gitee 单机部署

已验证的本地构建、Workbench / SSH 上传及交接流程见 [部署方法](docs/deployment.md)。

公开仓库支持匿名 HTTPS 拉取，不需要 Gitee Token，也不需要 GitHub 仓库或 GitHub Actions。

建议 Ubuntu 24.04、2 核 4GB、60GB SSD；演示起步可用 2 核 2GB、40GB SSD。这是配置估算，未经过负载测试。本地构建可以减少服务器构建时的 CPU 和内存占用，业务运行仍需要 PostgreSQL、Redis 和 Java。

云安全组开放网站 `80/443`，按需开放 SSH `22`。数据库和 Redis 用本机地址。

### 本地构建后上传（推荐）

在本机仓库根目录运行。需要 JDK 17+、Node.js 20.19+ / 22.13+ / 24+、npm 和 Maven；没有全局 Maven 时，脚本也会查找 `.tools/apache-maven-*/bin/mvn`，或通过 `--maven /路径/bin/mvn` 指定。工具目录不会打进发布包。

```bash
bash scripts/deploy/build-release.sh
```

产物为 `output/jixue-release.tar.gz`：包含 Java 17 后端 JAR、前端静态文件、安装脚本及 SHA-256 校验清单。Mac 构建的包可供 Linux 使用；前端通过同域 `/api` 请求后端，无需把服务器 IP 或域名写进构建产物。私有配置、源码、数据库、知识库文件和文章快照都不进包。构建流程只打包，不运行测试。

首次部署，把下面的 `服务器IP` 替换为实际地址，一条命令上传发布包和整份配置并执行安装：

```bash
bash scripts/deploy/deploy-release.sh --host root@服务器IP --env-file backend/.env.local
```

可用有免密码 sudo 权限的 SSH 用户代替 root。非标准 SSH 端口追加 `--port 2222`。有已解析到服务器的域名时追加 `--domain example.com --https`。

服务器校验包后安装 Java 17 运行环境、PostgreSQL、Redis、Nginx 并启动服务，不拉取代码、不安装 Node/Maven、不编译。低于 3GB 内存且没有 swap 时自动创建 4GB swap，Java 堆默认限制为 768MB。首次仍需访问 apt 和 AI 上游；也无需服务器访问 Gitee、npm 或 Maven 下载站。缺少 AI 配置时对应 AI 功能不可用。

后续更新只需在本机重新构建和上传，不用反复复制配置：

```bash
bash scripts/deploy/build-release.sh
bash scripts/deploy/deploy-release.sh --host root@服务器IP
```

更新复用服务器 `/etc/jixue/backend.env` 的数据库、JWT 和 AI 配置。更换配置时追加 `--env-file backend/.env.local`。服务器解压目录位于 `/srv/jixue/releases/时间戳-随机编号/release`，部署成功后删除上传的压缩包和临时配置副本，保留解压后的发布文件。

也可手工 `scp` 上传发布包和私有配置，解压后运行：

```bash
sudo bash /路径/release/scripts/deploy/ecs-bootstrap.sh --release-dir /路径/release --env-file /路径/jixue.env
```

### 服务器从 Gitee 拉取并构建（可选）

此方式需要服务器访问 Gitee、npm、Maven、NodeSource；低内存且没有 swap 的服务器会创建 4GB swap。

先从本机上传整份配置：

```bash
scp backend/.env.local root@服务器IP:/root/jixue.env
```

然后在服务器执行：

```bash
sudo -i
apt-get update
apt-get install -y git
mkdir -p /srv/jixue
git clone --depth 1 --branch main https://gitee.com/YiWeiSuoRu/xueji.git /srv/jixue/source
chmod 600 /root/jixue.env
bash /srv/jixue/source/scripts/deploy/ecs-bootstrap.sh --env-file /root/jixue.env
```

脚本会安装 Java、Node、Maven、PostgreSQL、Redis、Nginx，依次构建前后端，启动 systemd 服务。源码默认来自 Gitee。Linux 部署链路不调用 Windows 便携包下载脚本。没有 AI 配置文件时可省略 `--env-file`。需要域名和 HTTPS 时追加 `--domain example.com --https`。

生成的管理员账号是 `Admin`，初始密码保存在服务器 `/root/jixue-install-summary.txt` 中，配置文件权限为 `600`。已存在管理员在重复启动时保留原密码。

## 服务器构建模式的后续更新

```bash
sudo bash /srv/jixue/source/scripts/deploy/ecs-bootstrap.sh
```

更新自动复用服务器 `/etc/jixue/backend.env` 中的数据库、JWT 和 AI 配置。需更换配置时重新上传整份文件并追加 `--env-file /root/jixue.env`；已有管理员密码不会因 bootstrap 配置变化而重置。

更新保留 PostgreSQL 业务数据、`/opt/jixue/data/kb` 和 `/opt/jixue/data/snapshots`。需另外安排数据库与数据目录备份，以及快照保留期限。

## 运维入口

- 源码：`/srv/jixue/source`
- 运行配置：`/etc/jixue/backend.env`
- 部署状态：`/etc/jixue/deploy.env`
- 安装摘要：`/root/jixue-install-summary.txt`
- 后端状态：`systemctl status jixue-backend --no-pager`
- 后端日志：`journalctl -u jixue-backend -f`

Swagger 默认由 Nginx 屏蔽；服务器本机可访问 `http://127.0.0.1:8080/swagger-ui.html`。

## Windows 便携包

`scripts/package-backend-windows.ps1` 支持 `h2`、外部 PostgreSQL 和 `embedded` 三种包。Windows 工具安装脚本有独立的运行时下载来源；它们不属于 Linux / Gitee 服务器部署链路。
