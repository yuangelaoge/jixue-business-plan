# 迹学部署方法

默认采用本地构建、服务器运行的方式。源码来自 [Gitee](https://gitee.com/YiWeiSuoRu/xueji)，无需迁移到 GitHub。本文不记录密码、私钥或固定服务器地址；测试实例不作为永久部署目标。

## 1. 服务器准备

小规模测试已使用 Ubuntu 24.04、2 核 2GB、40GB 系统盘，并完成页面、登录和管理员查询验证。该配置适合少量用户试用，尚未经过并发负载测试。

- 安装脚本同时支持 Alibaba Cloud Linux 3 的 DNF 环境，必须使用 `--release-dir` 部署本地成品；DNF 模式不支持服务器源码构建。已确认官方源提供 Java 17、PostgreSQL 13、Redis 和 Nginx。
- 服务器运行 Java 17、PostgreSQL、Redis、Nginx 和后端 systemd 服务。
- 低于 3GB 内存时，Java 最大堆默认 768MB；没有 swap 时安装脚本自动创建 4GB swap。
- 公网开放 HTTP 80；需要 HTTPS 时开放 443。使用 SSH 时按需开放 22 或实际 SSH 端口。
- 数据库、Redis 和后端 8080 通过服务器本机访问，不需要开放公网。
- 记录当前实例的地域、实例 ID、公网 IP 和登录方式，不沿用已释放测试实例的地址。

公网 IP 可直接提供 HTTP 试用入口。HTTPS 需要可解析到服务器的域名和证书；开放 443 本身不会配置证书。

如果已有实例没有公网 IP、带宽为 0，需要先按用户授权在该实例上开通公网并确认网站安全组端口。选择按使用流量计费可以无需充值直接开通；实际公网流量会另行产生费用，应查看当前控制台报价和账户状态。只使用现有实例，遵守用户对充值和新增费用操作的限制。

## 2. 本地构建

在 `xueji` 仓库根目录运行：

```bash
bash scripts/deploy/build-release.sh
```

本地需要 JDK 17+、Node.js 20.19+ / 22.13+ / 24+、npm 和 Maven。脚本也会查找 `.tools/apache-maven-*/bin/mvn`，或可追加 `--maven /路径/bin/mvn`。

生成 `output/jixue-release.tar.gz`，包含前端静态文件、Java 17 后端 JAR、安装脚本和 SHA-256 校验清单。Mac 上构建的包可在 Linux 服务器使用。服务器无需拉取源码、安装 Node/Maven 或编译项目。

前端通过同域 `/api` 请求后端，无需把服务器地址写入构建产物。私有配置、数据库、上传内容和快照均不进入发布包。

## 3. 一份私有配置

首次使用模板：

```bash
cp backend/.env.example backend/.env.local
chmod 600 backend/.env.local
```

真实 AI 凭据只需填在这一份文件中，首次部署整份上传，不逐项复制。数据库密码、JWT 密钥和初始管理员密码可以留空，由安装脚本首次随机生成并保存。有效凭据不能提交 Git，也不能放进前端 `VITE_*` 变量。

服务器配置保存在 `/etc/jixue/backend.env`。后续发布默认复用它；只有更换配置时才重新上传。重复部署会保留现有数据库、数据目录和已存在管理员的密码。

初始账号为 `Admin`，初始密码保存在服务器私有 `/root/jixue-install-summary.txt`。持久数据库默认只初始化管理员；教师、学生和课程由管理员创建。

## 4. 选择可用连接方式

### Workbench 免密连接

阿里云控制台 Workbench 免密连接可用于部署。它可用并不表示服务器已配置 SSH 密码或密钥；不能据此假定本机 `ssh`、`scp` 或 `deploy-release.sh` 可以登录。

按当前用户授权连接 Workbench，通过其文件上传功能把以下文件放入服务器上的私有目录，例如 `/root/jixue-upload/`：

1. 本地 `output/jixue-release.tar.gz`。
2. 首次部署的私有 `backend/.env.local`，上传时可命名为 `jixue.env`。

在服务器 root 终端执行：

```bash
jixue_release_dir="/srv/jixue/releases/$(date -u '+%Y%m%dT%H%M%SZ')"
install -d -m 0700 "$jixue_release_dir"
tar -xzf /root/jixue-upload/jixue-release.tar.gz -C "$jixue_release_dir"
chmod 600 /root/jixue-upload/jixue.env
bash "$jixue_release_dir/release/scripts/deploy/ecs-bootstrap.sh" \
  --release-dir "$jixue_release_dir/release" \
  --env-file /root/jixue-upload/jixue.env
```

后续更新只上传新发布包，使用新的解压目录并省略 `--env-file`，复用服务器配置。安装脚本校验包、安装运行环境并启动服务。

### Workbench 无法连接时

如果 Workbench 连接失败而阿里云云助手可用，可在用户授权范围内改用 SSH 公钥登录：

1. 在本机生成专用于部署的 SSH 密钥，私钥权限设为 `600`，私钥仅保存在本机。
2. 通过云助手执行命令，将**公钥**追加到目标用户的 `~/.ssh/authorized_keys`，保留已有公钥。设置 `.ssh` 为 `700`、`authorized_keys` 为 `600`，所属用户保持正确。
3. 确认 SSH 服务和安全组端口可用，验证本机 SSH 登录，再上传发布包及私有配置。

此流程不需要修改服务器密码。只把公钥发送到服务器，不把 SSH 私钥交给云助手；交接时记录私钥在本机的文件路径。上传脚本可通过 `--identity /本机/部署私钥` 指定私钥，也可在本机 `~/.ssh/config` 中配置 `IdentityFile`。

### 已配置 SSH

先确认当前服务器的 SSH 用户、端口和登录凭据可用。首次部署在本地执行：

```bash
bash scripts/deploy/deploy-release.sh \
  --host root@服务器公网IP \
  --env-file backend/.env.local
```

可使用具备免密码 sudo 权限的用户代替 root；非标准 SSH 端口追加 `--port 端口号`。已有可解析域名时可追加 `--domain example.com --https`。

使用专用部署密钥的首次上传示例：

```bash
bash scripts/deploy/deploy-release.sh \
  --host root@服务器公网IP \
  --identity /本机/部署私钥 \
  --env-file backend/.env.local
```

使用 `--identity` 不需要把私钥加入系统钥匙串；上传脚本会将它传给 SSH 和 SCP，仍保留主机身份校验。

后续更新：

```bash
bash scripts/deploy/build-release.sh
bash scripts/deploy/deploy-release.sh --host root@服务器公网IP
```

SSH 私钥留在本机。需要助手使用时提供私钥文件路径、用户名和端口，并授权读取即可，无需把私钥内容粘贴到聊天中。

## 5. 完成标准

部署完成后进行以下验证，凭据和令牌不写入验证报告：

- 公网首页返回 200，显示迹学页面；初始 JS / CSS 资源返回 200，内容与发布包匹配。
- `POST /api/v1/auth/login` 成功取得登录令牌。
- 使用令牌访问 `GET /api/v1/auth/me`，身份与所选账号、角色一致。
- 管理员用户和课程列表能够读取。
- 安装脚本退出码为 0；`jixue-backend`、`nginx`、`postgresql` 和 Redis 处于运行状态。Ubuntu 的 Redis 服务名为 `redis-server`，Alibaba Cloud Linux 3 的服务名为 `redis`。

服务器状态和日志入口：

```bash
systemctl status jixue-backend nginx postgresql --no-pager
journalctl -u jixue-backend -n 100 --no-pager
nginx -t
```

Redis 状态按系统查看：Ubuntu 使用 `systemctl status redis-server --no-pager`，Alibaba Cloud Linux 3 使用 `systemctl status redis --no-pager`。

Swagger 默认在公网被 Nginx 屏蔽；服务器本机可访问 `http://127.0.0.1:8080/swagger-ui.html`。

## 6. 交接与测试结束

下次可以提供当前公网 IP、实例 ID、地域、登录方式，以及已登录云控制台或 SSH 的用户名、端口和本机私钥路径。私有配置可以提供本机文件路径并授权读取。

阿里云账号与双重验证凭据、SSH 私钥、私有 env 文件和管理员密码应自行保管。无需逐项粘贴到聊天里；交接记录只记录文件位置和连接方式。

测试后按用户授权释放测试实例，并检查关联磁盘和公网资源的保留情况。保留本地源码、部署脚本和私有配置的安全备份，供下一台服务器部署使用。
