# 本地开发运行指南

本文说明如何在 Windows 本机运行“开源乓协”，包括一键启动脚本、VS Code 前端开发、IDEA 后端调试和常见问题。

## 1. 本地需要哪些服务

本项目不是微服务架构，但完整运行需要四个进程：

| 服务 | 端口 | 作用 |
| --- | --- | --- |
| PostgreSQL | 5432 | 业务数据库，Flyway 启动时自动迁移 |
| Redis | 6379 | 登录刷新令牌、成员二维码等临时数据 |
| Spring Boot 后端 | 8080 | 提供 `/api/v1` 接口 |
| H5 前端 | 5176 | uni-app 浏览器预览，开发代理转发 `/api` |

四个都启动后访问：<http://127.0.0.1:5176>

## 2. 一键启动

在项目根目录双击：

```text
start-local.cmd
```

或在 PowerShell 中运行：

```powershell
.\scripts\start-all-local.ps1
```

脚本会依次完成：

1. 检查 Java、Node.js 和 `backend/.env.local`
2. 启动 PostgreSQL 并等待 5432 可连接
3. 启动 Redis 并等待 6379 可连接
4. 从 `backend/.env.local` 读取数据库与 JWT 配置，启动后端
5. 等待后端 `/actuator/health` 返回
6. 启动 H5 前端并等待 5176 返回
7. 打开浏览器

已经运行的服务会自动复用，不会重复启动。日志在：

```text
.localrun/logs/
```

运行状态记录在 `.localrun/services.json`，该目录已被 `.gitignore` 排除。

### 常用参数

```powershell
# 不自动打开浏览器
.\scripts\start-all-local.ps1 -NoBrowser

# 只启动 PostgreSQL、Redis、H5，后端留给 IDEA
.\scripts\start-all-local.ps1 -SkipBackend

# 只启动基础设施，前后端都由 IDE 启动
.\scripts\start-all-local.ps1 -SkipBackend -SkipFrontend

# 仅启动后端需要的数据库和缓存
.\scripts\start-all-local.ps1 -SkipFrontend

# 依赖目录不在默认位置时显式指定
.\scripts\start-all-local.ps1 `
  -PostgresBin "D:\pg_local\pg17\pgsql\bin" `
  -PostgresData "D:\pg_local\data" `
  -RedisHome "D:\redis\redis5.0"
```

默认自动查找：

- PostgreSQL bin：`D:\pg_local\pg17\pgsql\bin` 或系统 PATH
- PostgreSQL data：`D:\pg_local\data`
- Redis：`D:\redis\redis5.0`

### 停止服务

```powershell
.\scripts\stop-all-local.ps1
```

脚本只停止本次记录的进程；如果某个服务启动前已经在运行，不会强行停止它。

## 3. 前端：VS Code

推荐由一键脚本启动前端，VS Code 只负责改代码，保存后 HMR 自动刷新。

### 3.1 打开项目

在 VS Code 中打开：

```text
D:\Ping_Pong_Club\frontend
```

首次在新环境运行时安装依赖：

```powershell
npm install
```

### 3.2 启动方式

方式 A（推荐）：根目录运行 `start-local.cmd`，前端已在 5176 运行。

方式 B（前后端都自己调试）：

```powershell
# 只启动 PostgreSQL 和 Redis
.\scripts\start-all-local.ps1 -SkipBackend -SkipFrontend
```

然后在 VS Code 终端运行：

```powershell
cd D:\Ping_Pong_Club\frontend
npm run dev:h5 -- --host 127.0.0.1 --port 5176
```

Vite 已配置 `/api` 代理到 `http://127.0.0.1:8080`，不要直接请求错误端口。

### 3.3 常用命令

```powershell
npm run dev:h5          # 开发预览
npm run build:h5        # 构建 H5
npm run build:mp-weixin # 构建微信小程序
npx tsc --noEmit        # TypeScript 类型检查
```

## 4. 后端：IntelliJ IDEA

### 4.1 导入项目

1. IDEA 选择 **Open**，打开 `D:\Ping_Pong_Club\backend\pom.xml`，以 Maven 项目导入。
2. Project SDK 选择 **JDK 21**。
3. Maven 使用项目自带 Wrapper，不需要单独安装 Maven。

主类：

```text
org.opensourcepingpong.Application
```

### 4.2 配置运行项

创建一个 **Spring Boot** 或 **Application** 运行配置：

- Main class：`org.opensourcepingpong.Application`
- Working directory：`D:\Ping_Pong_Club\backend`
- JDK：21

环境变量从 `backend/.env.local` 复制，不要提交到 Git：

```text
SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/opensource_pingpong_dev
SPRING_DATASOURCE_USERNAME=<你的数据库用户>
SPRING_DATASOURCE_PASSWORD=<你的数据库密码>
SPRING_DATA_REDIS_HOST=127.0.0.1
SPRING_DATA_REDIS_PORT=6379
APP_JWT_SECRET=<你的 JWT 密钥>
```

IDEA 的环境变量输入框使用分号分隔；也可以安装 EnvFile 插件直接加载 `backend/.env.local`。

### 4.3 推荐调试流程

```powershell
# 启动数据库、缓存和前端，但不启动 8080 后端
.\scripts\start-all-local.ps1 -SkipBackend
```

然后点击 IDEA 的 Run/Debug。后端启动后：

- 后端：<http://127.0.0.1:8080>
- 健康检查：<http://127.0.0.1:8080/actuator/health>
- 前端：<http://127.0.0.1:5176>

如果 8080 已被一键脚本占用，IDEA 会报端口冲突。先执行 `.\scripts\stop-all-local.ps1`，再用 `-SkipBackend` 重新启动基础设施。

## 5. 成员审核演练

入会申请提交后状态为“待处理”。具备管理职务的账号才能进入审核后台：

- 副部长
- 部长
- 副会长
- 会长
- 指导老师

审核路径：

```text
我的 → 管理中心 → 成员审核 → 选择申请 → 通过 / 拒绝
```

审核通过后，申请人自动获得正式成员身份、初始积分 1400，并收到审核结果通知。

当前本地演示数据库已配置管理员账号 `demo_admin`，角色为 `VICE_MINISTER`。建议使用无痕窗口登录管理员，原窗口保留申请人账号，审批后切回申请人窗口查看结果。

管理员账号属于本地演示数据，不会随仓库分发；数据库重建后需要重新授权。

## 6. 首次换机配置

`backend/.env.local` 被 `.gitignore` 排除，不包含在仓库中。新机器需要：

1. 安装 JDK 21、Node.js 20+、PostgreSQL 17+、Redis。
2. 创建数据库与项目账号。
3. 创建 `backend/.env.local`，填入上表六项配置。
4. 启动后端，Flyway 会自动执行 `backend/src/main/resources/db/migration` 下的迁移。

仓库也保留了初始化辅助脚本：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-phase0-local.ps1 -AdminPasswordBase64 <PostgreSQL 管理员密码的 Base64>
```

不要把真实密码、Token 或 JWT Secret 写入 README、提交记录或 Git。

## 7. 多标签页演示

H5 的登录令牌保存在 `sessionStorage`，每个浏览器标签页相互隔离。可以在标签页 A 登录普通用户、标签页 B 登录管理员，分别刷新后仍保持各自的账号和页面，不会互相跳转。

首次使用此版本时，旧版 `localStorage` 中的登录状态不会自动迁移。请在每个标签页分别登录一次所需账号。

## 8. 常见问题

### 端口已被占用

```powershell
Get-NetTCPConnection -LocalPort 8080,5176,5432,6379 -State Listen
```

如果是本脚本启动的，使用 `stop-all-local.ps1` 停止；不要直接杀死来源不明的进程。

### 后端健康检查失败

查看：

```text
.localrun/logs/backend.log
.localrun/logs/backend-error.log
```

重点检查 PostgreSQL/Redis 是否在监听，以及 `.env.local` 的账号密码是否正确。

### 数据库启动失败

查看：

```text
.localrun/logs/postgres.log
.localrun/logs/postgres-error.log
```

如果数据目录来自非正常关机，PostgreSQL 会自动做崩溃恢复，首次启动可能多等几秒。

### 手机扫描成员二维码后打不开验证页

二维码现在编码前端验证页地址。手机需要能访问运行 H5 的电脑，可在 `frontend/.env.local` 配置局域网地址：

```text
VITE_PUBLIC_BASE_URL=http://192.168.1.10:5176
```

然后通过该局域网地址打开 H5 并让手机连接同一网络。`127.0.0.1` 在手机浏览器中指向手机自身，不能访问电脑上的开发服务器。

### 前端 5176 打不开

查看 `.localrun/logs/frontend.log` 与 `frontend-error.log`，确认 `frontend/node_modules` 已安装。
