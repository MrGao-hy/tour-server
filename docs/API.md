# tour-server 接口文档

> 配套前端：`tour-pc`（React + Vite）。本文档按当前后端源码整理，覆盖全部 25 个接口。
> 最近重建：2026-11-27（原文件误删后按代码重新生成，已包含导出 Excel、城市分布、登录开关、验证码图片等后续新增接口）。

---

## 1. 概述

### 1.1 基本信息

| 项目 | 说明 |
|---|---|
| 服务地址 | `http://127.0.0.1:8090` |
| 后端实际路径 | **无 context-path**，如 `/user/login`、`/daily/share/all` |
| 前端调用路径 | `/api/xxx`（`src/api/request.ts` 的 `baseURL` 为 `/api/`） |
| 代理规则 | vite / nginx 将 `/api` 代理到 8090 时**均需剥离 `/api` 前缀**（nginx 即 `proxy_pass` 结尾带斜杠） |
| 请求格式 | `application/json`；文件上传为 `multipart/form-data` |
| 单文件上限 | 100MB；单请求 500MB |
| 认证方式 | JWT，请求头 `Authorization: <token>`（**不加** `Bearer ` 前缀） |
| token 有效期 | 72 小时（`jwt.expiration-hours`） |

> ⚠️ 全站已不使用 `/ms`。`/api` 只是前端代理前缀，后端 Controller 本身没有这个前缀。
> 所以后端直连应为 `http://127.0.0.1:8090/user/login`，经代理访问才是 `http://127.0.0.1:3333/api/user/login`。
> 文件 URL 已统一**不带 `/api`**：后端映射 `/file/**`，代理层（vite/nginx）需将 `/file` **原样转发**到 8090（不剥离、不重写），否则图片无法访问。

### 1.2 统一响应格式

```json
{ "code": 0, "message": "成功", "data": { ... } }
```

- `code = 0` 成功，`data` 为业务数据；失败时 `code` 非 0，`message` 为错误说明。
- 前端响应拦截器：成功时直接返回 `data`；失败时弹 `message`，其中 `40001` / `40004` 会跳转登录页。
- **例外**：`GET /user/export` 直接返回二进制 Excel 流，不走 `Result` 包装。

### 1.3 错误码

| code | 含义 | 前端行为 |
|---|---|---|
| 0 | 成功 | 返回 data |
| 20001 | 参数错误 | 弹提示 |
| 30001 | 资源不存在 | 弹提示 |
| 30002 | 数据已存在（用户名/手机号重复） | 弹提示 |
| 40001 | 未登录或登录已失效 | 跳登录页 |
| 40002 | 没有权限访问 | 弹提示 |
| 40003 | 用户名或密码错误 | 弹提示 |
| 40004 | 登录已过期 | 跳登录页 |
| 40005 | 验证码错误 | 弹提示 |
| 40007 | 账号已被禁用（`login_enabled=false`） | 弹提示 |
| 50001 | 服务器内部错误 | 弹提示 |

> 未登录 / 无权限时 HTTP 状态仍为 200，通过响应体 `code` 判断。

### 1.4 权限级别

| 标记 | 含义 |
|---|---|
| 放行 | 无需 token（登录、注册、验证码、`/file/**`） |
| 需认证 | 携带有效 token 即可 |
| 管理员 | 需 `admin` 或 `manager` 角色（`@PreAuthorize`） |
| 本人或管理员 | 业务层按 `userId` / `isAdmin()` 判断 |

角色 value：`admin`（最高管理员）、`manager`（管理员）、`vip`（会员）、`normal`（普通用户，注册默认）。

> **用户列表、搜索、导出、城市分布均已放开为「需认证」**，所有登录用户都能查看；只有设置角色、启停登录这两类写操作仍限管理员。

---

## 2. 认证模块

### 2.1 获取图形验证码 `POST /api/user/login/verifyCode`

- 权限：放行
- 请求体：无（可传 `{}`）
- 响应：

```json
{
  "code": 0,
  "data": {
    "id": "9f2c1a...32位标识",
    "image": "data:image/png;base64,iVBORw0KGgo..."
  }
}
```

| 字段 | 说明 |
|---|---|
| `id` | 验证码标识，登录时作为 `uuid` 传回 |
| `image` | **完整的 data URL**（已含 `data:image/png;base64,` 前缀），可直接作为 `<img src>` |

> Hutool LineCaptcha，120×40、4 位字符、20 条干扰线；5 分钟有效，校验通过即失效。当前为单机内存缓存，多实例部署需换 Redis。

---

### 2.2 注册 `POST /api/user/register`

- 权限：放行

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| userName | string | 是 | 用户名（唯一） |
| password | string | 是 | 密码明文 |
| name | string | 否 | 真实姓名 |
| phone | string | 否 | 手机号（唯一，非空时校验） |
| email | string | 否 | 邮箱 |
| idCard | string | 否 | 身份证号 |
| signature / sex / birthDate | string | 否 | 签名 / 性别 / 生日（`yyyy-MM-dd`） |
| school / education / major / constellation | string | 否 | 学校 / 学历 / 专业 / 星座 |
| address / province / city / counties | string | 否 | 地区信息（地图分布统计依据） |
| douyinId | string | 否 | 抖音号 |

- 响应：`data: null`；成功自动分配 `normal` 角色、`loginEnabled=true`。
- 密码存储：`MD5(salt + 密码 + salt)` 循环 3 次转大写，salt 为 36 位大写 UUID（**与旧系统兼容**，存量用户密码如 `12345678` 可直接登录）。

---

### 2.3 登录 `POST /api/user/login`

- 权限：放行

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| userName | string | 是 | 账号，**支持用户名或手机号** |
| password | string | 是 | 密码明文 |
| uuid | string | 是 | 验证码 id（获取验证码接口返回的 `id`，**强制校验**） |
| code | string | 是 | 验证码值 |

- 响应：

```json
{ "code": 0, "data": { "token": "eyJhbGciOi..." } }
```

- 校验顺序：账号密码 → 登录开关（`40007`）→ 验证码（`40005`）；`uuid` / `code` 缺失同样返回 `40005`。
- 账号不存在或密码错误 → `40003`。

---

### 2.4 修改密码 `POST /api/user/change/password`

- 权限：需认证
- 请求体：`{ "oldPassword": "...", "newPassword": "..." }`
- 响应：`data: null`

---

## 3. 用户模块

### 3.1 用户信息 `POST /api/user/info`

- 权限：需认证
- 请求体：`{ "id": "用户ID" }`；`id` 为空或省略时返回**当前登录用户**（详情页查看他人时传 id）。
- 响应：`data` 为 `User` 对象（含 `roles`、`tags`、`avatar`、`douyinId`）。
- 年龄字段：响应**不含 `birthDate`**，改为返回 `age`（按生日换算的周岁整数，生日为空时为 `null`）；与用户列表 `age` 排序同一口径。
- 敏感信息：查看**自己**或当前登录用户具有 `admin`/`manager` 角色时返回完整 `idCard`/`phone`/`phoneBackup`；其余情况脱敏——身份证保留前 6 后 4（`320102********1234`），手机号/备用手机号保留前 3 后 4（`138****5678`）。

### 3.2 更新用户信息 `POST /api/user/editInfo`

- 权限：需认证（只能改自己）
- 请求体：`User` 对象（部分字段即可）
- 说明：服务端强制忽略 `id`、`userName`、`password`、`salt`、`loginEnabled`、`createTime`，防止越权改敏感字段（`password`/`salt` 另有 `@JsonIgnore` 双保险）；登录状态只能由管理员的设置接口修改。
- 响应：`data: null`

### 3.3 用户列表（分页）`POST /api/user/list`

- 权限：**需认证（所有登录用户可查看）**
- 请求体：`{ "current": 1, "size": 10, "orders": [{ "key": "age", "order": "desc" }] }`（后两项可选，默认 1 / 10）
- 排序 `orders[].key` 白名单：`age`（按生日换算，生日为空固定排最后）、`createTime`（注册日期）；`orders[].order`：`asc` / `desc`（默认 `asc`，`age` 升序 = 年龄从小到大）。可传多项按顺序生效（多级排序）；白名单外的 key 忽略；不传 `orders` 默认按注册时间倒序。请求示例：`{ "current": 1, "size": 10, "orders": [{ "key": "age", "order": "desc" }, { "key": "createTime", "order": "asc" }] }`
- 响应：`data` 为分页对象：

```json
{
  "records": [ /* User[]，含 roles、avatar */ ],
  "total": 103, "size": 10, "current": 1, "pages": 11
}
```

- 敏感信息：`admin`/`manager` 返回完整身份证/手机号；其余登录用户 `records[]` 中 `idCard`/`phone`/`phoneBackup` 一律脱敏（规则同 3.1）。

### 3.4 条件搜索 `POST /api/user/search`

- 权限：需认证
- 请求体：`{ "userName": "...", "phone": "...", "email": "...", "name": "...", "current": 1, "size": 10, "orders": [...] }`
- 搜索字段：`userName` / `phone` / `email` / `name` / `idCard` / `province` / `constellation` 模糊匹配（`LIKE`），`sex` 精确匹配，`birthYear` 按生日年份精确匹配；全不传返回全部。
- 按标签筛选：`tagId`（标签ID字符串，可与其它搜索字段叠加）；只有拥有该标签的用户参与匹配，无效 tagId 返回空页。
- 排序：`orders` 白名单同 3.3（`age` / `createTime`），不传默认注册时间倒序。
- 响应：`data` 为分页对象，`records` 为 `User[]`（含 `roles`、`tags`、`avatar`）；非 `admin`/`manager` 返回的 `idCard`/`phone`/`phoneBackup` 一律脱敏（规则同 3.1）。

### 3.5 导出用户 Excel `GET /api/user/export`

- 权限：需认证（所有登录用户）
- 请求：无参数
- 响应：**二进制流**，非 `Result` 包装
  - `Content-Type: application/vnd.ms-excel;charset=UTF-8`
  - `Content-Disposition: attachment;filename=<URL 编码的「用户数据.xls」>`
  - POI HSSFWorkbook 生成的 `.xls`，21 列：用户ID、名称、身份证号、手机号、备用手机号、抖音号、邮箱、签名、生日、头像id、真实名称、性别、学校、学历、专业、星座、地址、省、市、县/区、注册时间
  - 性别会转为「女/男/保密/未知」；用户ID 为 19 位雪花ID字符串；**不含 password、salt**
- 前端需用 `responseType: 'blob'` 单独请求，不能走通用拦截器（否则会被当 JSON 解包）。

### 3.6 用户地域分布 `GET /api/user/city/count`

- 权限：需认证（所有登录用户）
- 参数：`name`（可选）
- 响应：`data` 为 `{ name, value }[]`，供地图组件 `toolTipData` 直接使用。

**三级下钻逻辑**：

| 传参 | 行为 |
|---|---|
| 不传 | 按 `province` 分组，返回各省人数 |
| 传省名（如 `安徽省`） | 按该省下各 `city` 分组；无结果则回退按市查县 |
| 传市名 | 按该市下各 `counties` 分组 |
| 传县/区名 | 返回该县人数 |

```json
{ "code": 0, "data": [ { "name": "安徽省", "value": 15 }, { "name": "北京市", "value": 8 } ] }
```

> 空值行政区不参与统计。前端地图组件 `TheMap.tsx` 通过 `queryCityCountApi` 调用本接口。

### 3.7 上传头像 `POST /api/user/upload/avatar`

- 权限：需认证
- 请求格式：`multipart/form-data`，字段 `file`
- 响应：`data` 为 `UploadFile` 对象；自动更新用户的 `avatarFileId`，并删除旧头像（`d_upload_file` 记录与 MinIO 对象；若旧头像同时被分享引用则保留文件仅解除头像引用）。

### 3.8 启用 / 禁用登录 `POST /api/user/login/status`

- 权限：**管理员**（`admin` / `manager`）
- 请求体：`{ "userId": "...", "loginEnabled": false }`
- 说明：`false` 后该用户无法登录（`40007`），已签发 token 在后续请求中也会失效。
- 响应：`data: null`

### 3.9 用户列表按姓氏首字母分组 `GET /api/user/list/letter`

- 权限：需认证（所有登录用户可查看）
- 请求：无参数
- 说明：通讯录样式返回全部用户。按展示名称（优先真实姓名 `name`，为空取 `userName`）的姓氏拼音首字母分组；特殊姓氏多音字按姓氏读音修正（如曾→zeng、单→shan、解→xie、仇→qiu、查→zha、盖→ge、区→ou 等，复姓万俟/单于/尉迟/长孙取整体读音）；无法识别的（空名/数字/emoji 开头）归入 `#` 组且排最后。组内按姓名拼音排序。
- 响应：`data` 为分组数组（letter 字母升序，`#` 最后）：

```json
{
  "code": 0,
  "data": [
    {
      "letter": "C",
      "users": [
        {
          "id": "2125919860703444994",
          "name": "陈小明",
          "roles": ["normal"],
          "signature": "热爱旅行",
          "avatar": { "id": "...", "url": "http://127.0.0.1:3333/file/avatar/2026-07-25/xxx.jpg" }
        }
      ]
    },
    { "letter": "Z", "users": [ /* 曾、张、赵 ... */ ] }
  ]
}
```

| 字段 | 说明 |
|---|---|
| letter | 首字母 A-Z；无法识别归入 `#` |
| users[].id | 用户ID |
| users[].name | 展示名称（优先真实姓名，为空取用户名） |
| users[].roles | 权限角色 value 列表（`admin` / `manager` / `vip` / `normal`） |
| users[].signature | 个性签名 |
| users[].tags | 标签列表（`Tag[]`，按 sortOrder 升序；无标签为 `[]`） |
| users[].avatar | 头像 `{id, url}`，url 为后端动态拼接的完整地址，可直接渲染 |

> 只返回上述 6 个字段，不含手机号、身份证等敏感信息；实现见 `SurnamePinyinUtil`（特殊姓氏映射表 + TinyPinyin 兖底）。

---

## 4. 权限管理模块

### 4.1 角色列表 `GET /api/role/list`

- 权限：需认证
- 响应：`data` 为 `Role[]`：

```json
[
  { "id": 1, "value": "admin",   "label": "最高管理员", "description": "...", "sortOrder": 1 },
  { "id": 2, "value": "manager", "label": "管理员" },
  { "id": 3, "value": "vip",     "label": "会员" },
  { "id": 4, "value": "normal",  "label": "普通用户" }
]
```

### 4.2 设置用户角色 `POST /api/userRole/set/limit`

- 权限：**管理员**
- 请求体：

| 字段 | 类型 | 说明 |
|---|---|---|
| userId | string | 用户ID |
| roleIds | number[] | 角色ID集合（推荐） |
| roleId | string | 单个角色ID（兼容旧前端，`roleIds` 为空时生效） |

- 说明：**全量替换**（先删后插）。角色变更后用户需重新登录才能拿到含新角色的 token。
- 响应：`data: null`

---

## 5. 标签模块

> 表结构：`d_tag`（标签）+ `d_user_tag`（用户-标签多对多中间表）；标签 `id` 为 19 位雪花 ID **字符串**（前端 JS Number 无法安全表示，防精度丢失；请求与响应均用字符串）。
> 用户标签在用户信息 / 列表 / 搜索响应中通过非表字段 `tags` 返回（同 `roles` 的装配方式）。
>
> 建表语句：

```sql
CREATE TABLE `d_tag` (
  `id`          VARCHAR(32) NOT NULL                 COMMENT '主键（19位雪花ID字符串）',
  `name`        VARCHAR(50) NOT NULL                 COMMENT '标签名称（唯一）',
  `color`       VARCHAR(20) NULL                     COMMENT '颜色（#RRGGBB，可空，前端展示用）',
  `sort_order`  INT         NOT NULL DEFAULT 0       COMMENT '排序，越小越靠前',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME    NULL                     COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tag_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户标签';

CREATE TABLE `d_user_tag` (
  `id`          VARCHAR(32) NOT NULL                 COMMENT '主键（19位雪花ID字符串）',
  `user_id`     VARCHAR(32) NOT NULL                 COMMENT '用户ID（d_users.id）',
  `tag_id`      VARCHAR(32) NOT NULL                 COMMENT '标签ID（d_tag.id）',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '打标时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_tag` (`user_id`, `tag_id`),
  KEY `idx_tag_id` (`tag_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户-标签多对多关联';
```

> 已建表补列：`ALTER TABLE `d_tag` ADD COLUMN `color` VARCHAR(20) NULL COMMENT '颜色（#RRGGBB，可空，前端展示用）' AFTER `name`;`

### 5.1 新增标签 `POST /api/tag/add`

- 权限：**管理员**
- 请求体：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| name | string | 是 | 标签名称（唯一，≤50 字，重复返回 `30002`） |
| color | string | 否 | 颜色 `#RRGGBB`（可空，前端展示用，格式不对返回 `20001`） |
| sortOrder | number | 否 | 排序，越小越靠前（默认 0） |

- 响应：`data` 为新标签对象。

### 5.2 更新标签 `POST /api/tag/update`

- 权限：**管理员**
- 请求体：`{ "id": "19位标签ID", "name": "...", "color": "#409EFF", "sortOrder": 1 }`（`name` / `color` / `sortOrder` 可选，传了才更新；`color` 传空串清除颜色）
- 响应：`data: null`；标签不存在返回 `30001`，改名重复返回 `30002`。

### 5.3 删除标签 `POST /api/tag/delete`

- 权限：**管理员**
- 请求体：`{ "id": "19位标签ID" }`
- 说明：**级联删除** `d_user_tag` 中该标签的全部用户关联。
- 响应：`data: null`

### 5.4 标签列表 `GET /api/tag/list`

- 权限：需认证
- 响应：`data` 为 `Tag[]`（按 `sortOrder`、创建时间升序）：

```json
{ "code": 0, "data": [ { "id": "1896581234567890123", "name": "摄影", "color": "#409EFF", "sortOrder": 0, "createTime": "2026-12-23 10:00:00", "updateTime": "2026-12-23 10:00:00" } ] }
```

### 5.5 设置用户标签 `POST /api/tag/user/set`

- 权限：**管理员**
- 请求体：`{ "userId": "用户ID", "tagIds": ["标签ID1", "标签ID2"] }`
- 说明：**全量替换**（先删后插，与设置用户角色一致）；`tagIds` 为空数组或不传 = 清空该用户全部标签；含无效标签ID时整体失败（`30001`）。
- 响应：`data: null`

### 5.6 查询用户标签 `GET /api/tag/user?userId=`

- 权限：需认证
- 参数：`userId`（可选，不传默认当前登录用户）
- 响应：`data` 为 `Tag[]`（按 `sortOrder` 升序），无标签返回 `[]`。

---

## 6. 日常分享模块

> 数据模型：`用户 1:N 分享`，`分享 1:N 中间表 N:1 文件`。
> 三张表：`d_daily_share`（动态主表）、`d_upload_file`（文件明细）、`d_share_file`（关联中间表，含 `sort_order`）。
> 发布为**单事务**：动态 + 全部文件 + 关联同时成功或回滚；首个文件自动作为封面（`fileId` / `shareUrl`）。

### 6.1 发布日常 `POST /api/daily/share/upload`

- 权限：需认证
- 请求格式：`multipart/form-data`

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| file | file[] | 是 | 一个或多个图片/视频 |
| title | string | 否 | 分享标题 |
| content | string | 否 | 分享文字 |

- 响应：`data` 为 `DailyShare`（含 `files`）：

```json
{
  "id": "2125919860703444994",
  "userId": "...",
  "title": "周末爬山",
  "content": "天气很好",
  "fileId": "...",
  "shareUrl": "http://127.0.0.1:3333/api/file/daily_share/2026-11-27/xxx.jpg",
  "createTime": "2026-11-27 14:00:00",
  "files": [
    {
      "id": "...", "fileType": "image",
      "sizeBytes": 135168, "sizeText": "132.00KB",
      "url": "http://127.0.0.1:3333/api/file/daily_share/2026-11-27/xxx.jpg",
      "success": true
    }
  ],
  "fileCount": 1,
  "groupId": "2125919860703444994",
  "groupName": "周末爬山"
}
```

> `groupId` / `groupName` 为兼容前端旧字段的别名，值分别同 `id` / `title`。

### 6.2 全部日常（分页）`POST /api/daily/share/all`

- 权限：需认证
- 请求体：`{ "current": 1, "size": 10 }`（可省略，默认 1 / 10）
- 响应：`data` 为分页对象，`records` 为 `DailyShare[]`，每条含 `files`、`userName`、`avatar`、`fileCount`。
- 采用批量装配（一次查所有 shareId 的文件 + 发布人），避免 N+1。

### 6.3 指定用户的日常（分页）`POST /api/daily/share/user`

- 权限：需认证
- 请求体：

```json
{ "current": 1, "size": 10, "in": { "userId": "用户ID" } }
```

- `in.userId` 为空时默认查当前登录用户；`in.title` / `in.shareTitle` 为标题条件。
- 响应：同 6.2。

### 6.4 分享封面列表（分页）`POST /api/daily/share/covers`

- 权限：需认证
- 请求体：同 6.2（`current` / `size` / `in.userId` / `in.title`），`in.userId` 不传查全部用户
- 说明：轻量列表接口，每条只返回封面——封面是图片时返回**首图缩略图**，是视频时返回**视频截图**。后端 FFmpeg 解码首帧自动生成（等比缩到最长边 480px、JPEG），首次访问懒生成并缓存到 MinIO 独立的 `thumb/` 目录（对象名为 `thumb/{源对象path}`，如 `thumb/daily_share/2026-12-07/xxx.jpg`），生成成功后回写分享表 `thumb_path` 字段，后续请求直接读库返回；删除源文件或封面顺延时自动清理/置空；点开详情再调 5.5 拉全量文件。生成失败时降级：图片回退原图 URL，视频 `coverUrl` 为 null（前端按 `coverType` 显示占位图标）。
- 响应：`data` 为分页对象，`records` 为 `ShareCoverResponse[]`：

```json
{
  "shareId": "2125919860703444994",
  "title": "周末爬山",
  "coverUrl": "http://127.0.0.1:3333/file/thumb/daily_share/2026-12-07/xxx.jpg",
  "coverType": "image",
  "fileCount": 3,
  "createTime": "2026-12-07 14:00:00",
  "userId": "...",
  "userName": "陈小明",
  "avatar": { "id": "...", "url": "http://127.0.0.1:3333/file/avatar/2026-07-25/xxx.jpg" }
}
```

| 字段 | 说明 |
|---|---|
| shareId | 分享ID（详情 / 删除等接口使用） |
| coverUrl | 封面地址（完整 URL）；视频截图生成失败时为 null |
| coverType | 封面类型：`image` / `video` |
| fileCount | 分享下的文件总数 |
| createTime | 发布时间 `yyyy-MM-dd HH:mm:ss` |
| userName / avatar | 发布人昵称 / 头像（完整 URL） |

### 6.5 分享详情 `POST /api/daily/share/detail`

- 权限：需认证
- 参数：`?id=<分享ID>`
- 响应：`data` 为 `DailyShare`（含完整 `files` 列表）。

### 6.6 某分享下的文件列表 `GET /api/daily/share/files`

- 权限：需认证
- 参数：`?shareId=<分享ID>`
- 响应：`data` 为 `UploadFile[]`，按 `sort_order` 排序。

### 6.7 删除单个文件 `POST /api/daily/share/delete`

- 权限：需认证（**本人或管理员**）
- 参数：`?id=<文件ID>`
- 说明：同时删库记录、中间表关联与 MinIO 对象；若删的是封面，自动顺延下一个文件为封面。
- 响应：`data: null`

### 6.8 删除整个分享 `POST /api/daily/share/delete/group`

- 权限：需认证（**本人或管理员**）
- 参数：`?groupId=<分享ID>`
- 说明：级联删除该分享下全部文件、关联与动态记录。
- 响应：`data: null`

### 6.9 从已上传文件创建分享 `POST /api/daily/share/create`

- 权限：需认证（仅能使用本人上传的文件）
- 请求体：`{ "fileIds": ["文件ID", ...], "title": "...", "content": "..." }`
- 说明：配合分片上传使用——大文件先经 6.3 分片上传拿到文件 ID，再调本接口组装分享。`fileIds` 顺序即文件顺序，第一个作封面。
- 响应：`data` 为 `DailyShare`（含 `files`），同 6.1。

---

## 7. 文件模块

### 7.1 文件访问 `GET /file/**`

- 权限：**放行**（`<img>` / `<video>` 无法携带 Authorization 头，`SecurityConfig` 用 `WebSecurityCustomizer` 完全绕过安全链）
- 示例：`GET /file/daily_share/2026-11-27/xxx.jpg`、`GET /file/avatar/2026-07-25/1784967866308.jpg`
- 实现：`FileController` 从 MinIO（桶 `diary`）取对象流原样返回，透传 `Content-Type` / `Content-Length`；支持 **HTTP Range 断点请求**（`Range: bytes=x-y` → `206` + `Content-Range`，区间经 `offset`/`length` 转发 MinIO），`<video>` 可拖进度条；无 `Range` / 多区间 / 语法非法回 `200` 全量，起点越界回 `416`。
- 防护：空路径或含 `..` → `20001`；对象不存在 → 404。
- 兼容：历史迁移数据 url 含 `diary/` 前缀，后端会自动剥离（MinIO 中真实对象名不含它）；存量库中旧相对路径 `/api/file/...` 仅保留在入库字段，返回前端的 URL 一律重拼为当前前缀。

> 文件 URL 由后端动态拼成**完整地址**返回（库里仍存相对路径），且统一**不带 `/api`**：`入口地址/file/path`，如 `http://127.0.0.1:3333/file/daily_share/...`。默认（`PUBLIC_BASE_URL` 留空）按每次请求的入口自动生成——从 `127.0.0.1:3333` 访问就返回 `127.0.0.1:3333` 的地址，从局域网 IP 或域名访问同理，IP/端口/域名变化均无需改配置；显式设置 `PUBLIC_BASE_URL` 则固定使用它（生产推荐，https 域名）。
> 完整 URL 免疫 uni-app H5 的站点基路径拼接等前端环境差异，各端直接渲染透传即可，不再需要 withApiPrefix / resolveFileUrl 拼接。

### 7.2 删除上传文件（通用）`POST /api/file/delete`

- 权限：需认证（**本人或管理员**）
- 请求体：`{ "id": "文件ID", "url": "..." }`（`url` 可选，兼容旧前端）
- 说明：若删除的是当前头像，自动清空用户的头像引用。
- 响应：`data: null`

### 7.3 分片上传（大文件）`POST /api/file/upload/*`

> 单请求只携带一片，绕开单请求体积限制；失败只重传缺失分片；配合旧 `uploadId` 可断点续传。
> 适用于大视频等大文件；小图仍走 3.7 / 5.1 直传。
> **切片要求：除最后一片外每片 ≥ 5MiB**（S3 合并的硬限制），建议固定 8MiB。

#### 6.3.1 初始化 `POST /api/file/upload/init`

- 权限：需认证
- 请求体：`{ "resumeUploadId": "上次中断的uploadId" }`（可省略）
- 响应：`data`：

```json
{ "uploadId": "b1c2...", "uploadedChunks": [0, 1, 3] }
```

> `resumeUploadId` 下已有分片则原样返回该 id 与已传分片序号（断点续传，前端跳过这些分片）；否则生成新 id，`uploadedChunks` 为空。

#### 6.3.2 上传分片 `POST /api/file/upload/chunk`

- 权限：需认证
- 请求格式：`multipart/form-data`：`uploadId` + `chunkIndex`（从 0 开始）+ `file`
- 分片存入 MinIO 临时目录 `tmp/{uploadId}/{chunkIndex}`，可乱序/并发上传，重复上传幂等覆盖
- 响应：`data: null`

#### 6.3.3 合并入库 `POST /api/file/upload/complete`

- 权限：需认证
- 请求体：

| 字段 | 类型 | 说明 |
|---|---|---|
| uploadId | string | 会话 ID |
| fileName | string | 原始文件名（决定扩展名） |
| fileSize | number | 文件总字节数（合并后强校验，不符则拒绝并清理） |
| chunkCount | number | 分片总数（须与已传分片数一致） |
| source | string | 可选，业务目录（默认 `daily_share`） |

- 流程：校验分片齐全 → `composeObject` 合并为 `{source}/{date}/{storedName}` → 校验总大小 → 写 `d_upload_file` → 清理临时分片
- 响应：`data` 为 `UploadFile`（含完整 URL），同直传；拿到 `data.id` 后可调 5.9 组装分享

#### 6.3.4 中止 `POST /api/file/upload/abort`

- 权限：需认证
- 请求体：`{ "uploadId": "..." }`
- 说明：清理该会话全部临时分片。上传彻底放弃时调用，避免垃圾残留
- 响应：`data: null`

#### 前端对接要点

1. 切片：`chunkSize = 8 * 1024 * 1024`，`chunkCount = Math.ceil(file.size / chunkSize)`
2. `uploadId` 存 `localStorage`（键含文件名+大小），中断后用 `init` 续传
3. 分片可并发 2-3 个加速；单片失败仅重试该片
4. 全部传完调 `complete`；彻底放弃调 `abort`

---

## 8. 数据结构

### 8.1 User（`d_users`）

| 字段 | 类型 | 说明 |
|---|---|---|
| id | string | 19 位雪花 ID |
| userName / name | string | 用户名 / 真实姓名 |
| password / salt | string | 密码密文 / 盐，**仅服务端加密校验用，所有接口均不返回**（`@JsonIgnore`） |
| phone / phoneBackup | string | 主号 / 备用号 |
| email / idCard | string | 邮箱 / 身份证 |
| avatarFileId | string | 头像文件ID |
| avatar | `{id,url}` | **非表字段**，由 `avatarFileId` 装配 |
| roles | `Role[]` | **非表字段**，角色列表 |
| tags | `Tag[]` | **非表字段**，标签列表（标签模块） |
| douyinId | string | 抖音号 |
| loginEnabled | boolean | 是否允许登录 |
| signature / birthDate / sex | string | 签名 / 生日 / 性别 |
| school / education / major / constellation | string | 学校 / 学历 / 专业 / 星座 |
| province / city / counties / address | string | 地区 |
| createTime / updateTime | datetime | 时间戳 |

> 所有返回 `User` 的接口都装配 `roles` + `tags` + `avatar`（列表、搜索、详情、当前用户一致）。

### 8.2 DailyShare（`d_daily_share`）

`id`、`fileId`（封面文件ID）、`userId`、`title`、`content`、`shareUrl`（封面地址）、`thumb_path`（封面缩略图对象路径，`thumb/` 目录，懒生成后回写）、`createTime`、`updateTime`；
非表字段：`files`、`userName`、`avatar`、`groupId`（= id）、`groupName`（= title）、`fileCount`。

### 8.3 UploadFile（`d_upload_file`）

`id`、`userId`、`primaryName`、`extension`、`fileType`（image/video…）、`sizeBytes`、`sizeText`、`path`、`fileName`、`url`、`createTime`、`updateTime`；非表字段 `success`、`message`（上传结果）。

### 8.4 表关系

| 表 | 说明 |
|---|---|
| `d_users` | 用户（含 `login_enabled`） |
| `d_daily_share` | 分享动态（`title` / `file_id` / `share_url`） |
| `d_upload_file` | 上传文件记录 |
| `d_share_file` | 分享-文件关联中间表（`share_id` / `file_id` / `sort_order`） |
| `d_role` / `d_user_role` | 角色 / 用户角色关联 |
| `d_tag` / `d_user_tag` | 用户标签 / 用户标签关联（多对多） |

---

## 9. 启动与联调

```bash
# 环境变量（均有默认值，生产环境务必替换）
export DB_USER=root
export DB_PASSWORD=<数据库密码>
export JWT_SECRET=<随机长字符串>
export PUBLIC_BASE_URL=            # 留空（默认）= 动态模式：按请求入口自动生成；生产设为 https 域名固定使用
export MINIO_ENDPOINT=http://127.0.0.1:9000
export MINIO_ACCESS_KEY=<access key>
export MINIO_SECRET_KEY=<secret key>

mvn spring-boot:run                 # 默认 8090
mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=8091"  # 换端口需同步改 vite proxy
```

- 依赖：JDK 21、Maven、MySQL 8、MinIO（需预先创建 `diary` 桶）。
- 前端：`tour-pc` 的 `vite.config.ts` 将 `/api` → `http://127.0.0.1:8090` 并剥离 `/api`；**文件访问另配 `/file` → `http://127.0.0.1:8090` 原样转发（不重写路径）**；生产 nginx 同理：`/api` 剥离转发（`proxy_pass` 结尾带斜杠）+ `/file` 原样转发（结尾不带斜杠）；地图 GeoJSON 走 `/api/aliyun` 代理。
- 换端口时**只需改 Vite 的 proxy target**，接口路径本身不变。

## 10. 注意事项

- 密码算法必须与旧系统一致（`MD5(salt + pwd + salt)` × 3 转大写），否则存量用户无法登录。
- 验证码为单机内存缓存，多实例部署需换 Redis。
- 导出接口返回二进制流，前端须用 blob 方式单独请求。
- 角色变更后需重新登录才会刷新 token 内的角色。
- 前端仍有 `/apply/*`、`/mount/query/list` 等旧模块调用，当前后端未提供这些接口。
