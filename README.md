# tour-server

**tour-server 是一个「日常分享（图文日记 / 朋友圈式动态）」应用的纯后端 API 服务。** 用户注册登录后，可以发布带多张图片的"日常"，按时间线浏览大家的分享；管理员则可以管理用户、导出数据、查看统计。

配套前端：`tour-pc`（React + Vite，将 `/api` 代理到本服务 8090 端口并剥离 `/api` 前缀）。

## 这个项目能干什么？

把它想象成一个**私人版的图文分享社区**，分为三类使用角色：

| 角色 | 能做什么 |
|---|---|
| 游客 | 注册账号（带图片验证码）、登录 |
| 普通用户 | 发布/浏览/删除图文日常、管理个人信息与头像、修改密码 |
| 管理员 | 用户分页列表与搜索、启用/禁用用户登录、设置用户角色、导出用户 Excel、查看城市分布统计 |

核心业务流程：

1. **注册 / 登录**：验证码校验 → 支持用户名或手机号登录 → 签发 JWT（72 小时有效）。
2. **发布日常**：标题 + 多张图片一次提交，文件存入 MinIO，数据库三表（分享 / 文件 / 关联）事务化落库，首个文件自动作为封面。
3. **浏览日常**：全部分享分页、我的分享分页、分享详情、某条分享的文件列表；查询无 N+1。
4. **删除**：可删单个文件或整组分享；删除封面后自动顺延下一个文件为封面；事务提交后才清理 MinIO 中的对象，保证数据与文件一致。
5. **账号管控**：管理员禁用某用户后，该用户已签发的 token 在后续请求中立即失效，且无法重新登录。

## 功能特性

### 用户与认证
- 注册 + 图片验证码防刷
- 登录支持**用户名或手机号**
- JWT 无状态认证（`Authorization` 请求头）
- 修改密码、查看/编辑个人信息、上传头像
- 登录开关（`d_users.login_enabled`）：禁用后登录返回 `40007`，旧 token 即时失效

### 日常分享
- 多文件一次发布（单文件 ≤ 100MB，单请求 ≤ 500MB）
- 分页列表（全部 / 本人）、详情、文件列表
- 删除单文件 / 删除整组，封面自动维护
- 权限隔离：仅本人或管理员可删除

### 文件存储
- 全部文件存 **MinIO 对象存储**（桶 `diary`），不再支持本地磁盘
- 服务端代理访问：`/api/file/**`（后端校验后从 MinIO 取流返回）

### 后台管理
- 用户分页列表、关键字搜索
- 用户数据导出 Excel（`.xls`，POI）
- 用户城市分布统计
- 角色列表、设置用户角色 / 权限

## 技术栈

- Java 21 / Spring Boot 3.3.5
- MyBatis-Plus 3.5.7 + MySQL 8（库名 `tour`）
- Spring Security + JWT（jjwt 0.12.6）
- MinIO 8.5.17（对象存储）
- Hutool（MD5 加盐、验证码、工具类）
- Apache POI 5.1.0（Excel 导出）
- Lombok

## 系统架构

```
tour-pc (React 前端)
    │  /api/** （代理并剥离 /api）
    ▼
tour-server (Spring Boot, :8090)
    ├── MySQL 8  ── 业务数据（tour 库）
    └── MinIO    ── 图片/头像等文件（diary 桶）
```

## 快速启动

环境要求：JDK 21、Maven、MySQL 8（`tour` 库）、MinIO（需已创建 `diary` 桶）。

```bash
export DB_USER=root
export DB_PASSWORD=<数据库密码>
export JWT_SECRET=<生产环境随机密钥>
export MINIO_ENDPOINT=http://127.0.0.1:9000
export MINIO_ACCESS_KEY=<MinIO access key>
export MINIO_SECRET_KEY=<MinIO secret key>

mvn spring-boot:run
```

服务地址：`http://127.0.0.1:8090`（接口无前缀，如 `/user/login`；前端经 `/api` 代理访问）。

若 8090 端口被占用：

```bash
mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=8091"
```

## 主要接口一览

| 模块 | 接口 | 说明 |
|---|---|---|
| 用户 | `POST /user/register` | 注册 |
| | `POST /user/login` | 登录（用户名或手机号） |
| | `POST /user/login/verifyCode` | 获取图片验证码 |
| | `POST /user/change/password` | 修改密码 |
| | `POST /user/info` / `POST /user/editInfo` | 查看 / 编辑个人信息 |
| | `POST /user/upload/avatar` | 上传头像 |
| 日常分享 | `POST /daily/share/upload` | 发布日常（多文件） |
| | `POST /daily/share/all` | 全部分享分页 |
| | `POST /daily/share/user` | 我的分享分页 |
| | `POST /daily/share/covers` | 封面列表（首图缩略图 / 视频截图） |
| | `POST /daily/share/detail` | 分享详情 |
| | `GET /daily/share/files` | 分享文件列表 |
| | `POST /daily/share/delete` / `POST /daily/share/delete/group` | 删单文件 / 删整组 |
| 文件 | `GET /file/**` | 文件访问（MinIO 代理） |
| | `POST /file/delete` | 删除文件 |
| | `POST /file/upload/init` / `chunk` / `complete` / `abort` | 大文件分片上传（断点续传） |
| 管理 | `POST /user/list` / `POST /user/search` | 用户分页 / 搜索 |
| | `GET /user/export` | 导出用户 Excel |
| | `GET /user/city/count` | 城市分布统计 |
| | `GET /role/list` / `POST /userRole/set/limit` | 角色列表 / 设置用户权限 |
| | `POST /user/login/status` | 启用 / 禁用用户登录（仅管理员） |
| 标签 | `POST /tag/add` / `POST /tag/update` / `POST /tag/delete` | 标签增删改（仅管理员） |
| | `GET /tag/list` | 标签列表 |
| | `POST /tag/user/set` / `GET /tag/user` | 给用户设置 / 查询标签（多对多） |

## 项目结构

```
src/main/java/com/tour/server/
├── controller/    # UserController / DailyShareController / FileController
├── service/       # 业务接口
│   └── impl/      # 业务实现（事务、MinIO 文件存储、鉴权）
├── mapper/        # MyBatis-Plus Mapper（含 ShareFileMapper）
├── entity/        # User / DailyShare / UploadFile / ShareFile / Role / UserRole
├── dto/           # request / response
├── security/      # JWT 工具、认证过滤器、登录用户
├── config/        # Security / MyBatis-Plus / MinIO 配置
├── common/        # 统一响应、错误码、全局异常处理
└── utils/         # Excel 导出等工具
```

## 数据库表

| 表 | 说明 |
|---|---|
| d_users | 用户表（含 `login_enabled` 登录开关） |
| d_daily_share | 日常分享（`title` / `file_id` 封面 / `share_url`） |
| d_upload_file | 上传文件记录 |
| d_share_file | 分享-文件关联中间表 |
| d_role | 角色表 |
| d_user_role | 用户角色关联 |

关系：`用户 1:N 分享`，`分享 1:N 中间表 N:1 文件`。

## 注意事项

- 数据库密码、JWT 密钥、MinIO 密钥均通过环境变量注入，不要写死进 `application.yml`；JWT 密钥生产环境必须替换。
- MinIO 服务必须可用且 `diary` 桶已创建，否则文件相关功能无法工作。
- 验证码当前为单机内存存储，多实例部署需换 Redis。
- MySQL 连接默认指向 `127.0.0.1:3306/tour`，可通过修改 `application.yml` 或环境变量调整。
