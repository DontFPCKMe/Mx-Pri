# 云湖 (Yunhu) Android v1.6.46 新增与更新 API 开发者文档

> **对比基准**：[`yh-Tpdev/yhchatAPI`](https://github.com/yh-Tpdev/yhchatAPI/tree/main/src/api)（`main` 分支 `src/api` 与 `src/full.proto`）  
> **目标客户端版本**：`yunhu-1.6.46.apk`（Flutter / Dart 3.14.4 ARM64 AOT）  
> **文档定位**：面向第三方客户端、SDK 与机器人开发者的**可直接调用级接口规范**，所有请求方法、路径、Header、JSON 字段与 Protobuf Tag 均从 `1.6.46` 客户端二进制对象池与 `BuilderInfo` 描述符中精确提取。

---

## 目录

1. [全局约定、新增域名与请求头规范](#1-全局约定新增域名与请求头规范)
2. [OAuth2 第三方应用授权 API (`oauth2.jwzhd.com`)](#2-oauth2-第三方应用授权-api-oauth2jwzhdcom)
3. [用户个人 API 密钥管理 (`/v1/user/api-keys`)](#3-用户个人-api-密钥管理-v1userapi-keys)
4. [湖畔 (Lakeside) 完整创作、审核与屏蔽 API (`/v1/lakeside/*`)](#4-湖畔-lakeside-完整创作审核与屏蔽-api-v1lakeside)
5. [AI Token 算力商品、订单与消耗记录 API (`/v1/token/*`)](#5-ai-token-算力商品订单与消耗记录-api-v1token)
6. [青少年模式 API (`/v1/teenage/*`)](#6-青少年模式-api-v1teenage)
7. [用户邀请裂变与公测进度排行 API (`/v1/user/invite/*`)](#7-用户邀请裂变与公测进度排行-api-v1userinvite)
8. [消息模块新增 API (`/v1/msg/*`)](#8-消息模块新增-api-v1msg)
9. [群聊管理、群消息屏蔽与群标签新增 API (`/v1/group/*`, `/v1/group-tag/*`)](#9-群聊管理群消息屏蔽与群标签新增-api-v1group-v1group-tag)
10. [机器人、大模型/MCP、快捷菜单与指令更新 API (`/v1/bot/*`, `/v1/menu/*`, `/v1/instruction/*`)](#10-机器人大模型mcp快捷菜单与指令更新-api-v1bot-v1menu-v1instruction)
11. [云盘秒传预检、WebDAV 挂载加密列表与表情上传凭证 (`/v1/disk/*`, `/v1/mount-setting/*`, `/v1/misc/*`)](#11-云盘秒传预检webdav-挂载加密列表与表情上传凭证)
12. [用户账号、通知配置、内测申请与好友黑名单/分享 (`/v1/user/*`, `/v1/beta/*`, `/v1/friend/*`)](#12-用户账号通知配置内测申请与好友黑名单分享)
13. [社区帖子与评论管理新增 API (`/v1/community/*`)](#13-社区帖子与评论管理新增-api-v1community)
14. [金币商城订单、广告任务与 VIP 支付订单 API (`/v1/coin/*`, `/v1/vip/*`)](#14-金币商城订单广告任务与-vip-支付订单-api-v1coin-v1vip)
15. [WebRTC P2P 文件直传与 LiveKit 音视频通话补全 API (`/v1/file/*`, `/v1/live/*`)](#15-webrtc-p2p-文件直传与-livekit-音视频通话补全-api-v1file-v1live)
16. [WebSocket 实时协议新增 `cmd` 与机器人长连接订阅](#16-websocket-实时协议新增-cmd-与机器人长连接订阅)
17. [Protobuf (`full.proto`) 新增 Message 与字段增量定义](#17-protobuf-fullproto-新增-message-与字段增量定义)

---

## 1. 全局约定、新增域名与请求头规范

### 1.1 服务域名一览

未特别说明时，接口基础域名均为 `https://chat-go.jwzhd.com`。`v1.6.46` 涉及的新增/核心服务端点如下：

| 服务用途 | 基础地址 | 说明 |
| :--- | :--- | :--- |
| 主业务 API | `https://chat-go.jwzhd.com` | 默认 REST / Protobuf 接口域名 |
| **OAuth2 授权服务（新增）** | `https://oauth2.jwzhd.com` | 第三方网页/应用唤起云湖账号授权登录 |
| **机器人事件长连接（新增）** | `wss://ws.jwzhd.com/subscribe?token=<BOT_TOKEN>` | 免公网 Webhook 接收机器人订阅事件 |
| 客户端 IM WebSocket | `wss://chat-ws-go.jwzhd.com/ws` | 客户端消息、状态、信令实时推送 |
| 机器人 MCP 接入点 | `https://chat-go.jwzhd.com/mcp` | Streamable HTTP，`Authorization: Bearer <BOT_TOKEN>` |
| 音视频 SFU 服务 | `wss://livekit.jwznb.com` | LiveKit 语音/视频通话媒体流服务 |
| WebRTC TURN 中继 | `turn:coturn.jwznb.com:3478?transport=udp` | P2P 文件直传辅助穿透服务 |

### 1.2 通用请求头

| Header 名称 | 必填 | 示例值 | 说明 |
| :--- | :---: | :--- | :--- |
| `token` | 是 | `nj104901-...` | 用户登录凭证（除登录/注册/OAuth 预查询外均需携带） |
| `Content-Type` | 是 | `application/json; charset=utf-8` 或 `application/x-protobuf` | **必须与接口协议严格匹配**，否则服务端直接返回 HTTP `404` 或解析失败 |
| `Device-Id` | 部分必填 | `u:550e8400-e29b-41d4-a716-446655440000` | `1.6.46` 在消息发送、转发、通话、P2P 文件传输等接口会注入该头；客户端生成格式支持 `i:<16位标识>`、`w4:<16位标识>` 或 `u:<自定义设备ID>` |

### 1.3 通用 JSON 响应包裹结构

未特殊说明的 JSON 接口，成功响应统一为：

```json
{
  "code": 1,
  "msg": "success",
  "data": {}
}
```

---

## 2. OAuth2 第三方应用授权 API (`oauth2.jwzhd.com`)

`v1.6.46` 新增完整的云湖 OAuth2 客户端确认授权流程（`yhchatAPI` 未收录）。所有接口域名均为 **`https://oauth2.jwzhd.com`**。

### 2.1 客户端唤起链接 (Universal Link / Deep Link)

网页端发起 OAuth 授权后引导客户端打开以下链接（`request_id` 正则校验为 `^[A-Za-z0-9_-]{27}$`）：

```text
https://oauth2.jwzhd.com/oauth/app/open?request_id=<27位请求ID>
yunhu://oauth/app/open?request_id=<27位请求ID>
```

### 2.2 查询 OAuth 授权请求详情

```http
GET https://oauth2.jwzhd.com/oauth/app/request?id=<request_id>
```

**Query 参数**：

| 参数名 | 类型 | 必填 | 说明 |
| :--- | :--- | :---: | :--- |
| `id` | `string` | 是 | 27 位 `request_id` |

**响应体 (`200 OK`)**：

```json
{
  "client_name": "示例第三方应用",
  "client_domain": "example.com",
  "scope": "openid profile user_info",
  "status": "pending"
}
```

- `scope` 已知权限值映射：
  - `openid`：获取你的用户标识
  - `profile` / `user_info`：获取你的昵称和头像
- `status` 状态说明：若已处理或失效，会返回已完成、已拒绝、已使用或 `expired`（已过期，需回到网页重新发起）；失败时返回 `{"error": "..."}`。

### 2.3 同意 OAuth 授权请求

```http
POST https://oauth2.jwzhd.com/oauth/app/approve
Content-Type: application/json
```

**请求体**：

```json
{
  "request_id": "AbCdEfGhIjKlMnOpQrStUvWxYz1",
  "token": "<当前登录用户的云湖token>"
}
```

**响应体**：成功返回授权确认结果 JSON；失败返回 `{"error": "错误原因"}`。

### 2.4 拒绝 OAuth 授权请求

```http
POST https://oauth2.jwzhd.com/oauth/app/deny
Content-Type: application/json
```

**请求体**：

```json
{
  "request_id": "AbCdEfGhIjKlMnOpQrStUvWxYz1",
  "token": "<当前登录用户的云湖token>"
}
```

---

## 3. 用户个人 API 密钥管理 (`/v1/user/api-keys`)

`v1.6.46` 新增用户级个人脚本 API 密钥管理（区别于机器人 Token，支持为不同自动化脚本生成独立密钥并单独撤销）。采用标准 RESTful 风格。

### 3.1 获取 API 密钥列表

```http
GET /v1/user/api-keys
token: <USER_TOKEN>
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "keys": [
      {
        "keyId": "key_01J...",
        "name": "我的自动化脚本",
        "maskedKey": "yh_****abcd",
        "createdAt": 1767225600,
        "lastUsedAt": 1767229200
      }
    ]
  }
}
```

### 3.2 创建新的 API 密钥

```http
POST /v1/user/api-keys
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "name": "桌面端脚本密钥"
}
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "keyId": "key_01J...",
    "name": "桌面端脚本密钥",
    "apiKey": "yh_live_xxxxxxxxxxxxxxxxxxxxxxxx",
    "maskedKey": "yh_****xxxx",
    "createdAt": 1767225600
  }
}
```

> **注意**：明文 `apiKey` 仅在创建时返回一次，后续通过 `GET /v1/user/api-keys` 仅返回脱敏后的 `maskedKey`。

### 3.3 撤销（删除）指定 API 密钥

```http
DELETE /v1/user/api-keys/{keyId}
token: <USER_TOKEN>
```

**路径参数**：`keyId` 为密钥唯一 ID（撤销后立即失效）。  
**响应体**：`{"code": 1, "msg": "success"}`

---

## 4. 湖畔 (Lakeside) 完整创作、审核与屏蔽 API (`/v1/lakeside/*`)

现有 `yhchatAPI` 仅收录了 `POST /v1/lakeside/list`。`v1.6.46` 完整实现了湖畔卡片详情、投递发布、草稿箱、撤回审核、上下架与发布者屏蔽体系，共 **14 个接口**。

### 4.1 获取湖畔推荐流（参数更新）

```http
POST /v1/lakeside/list
token: <USER_TOKEN>
Content-Type: application/json
```

**更新点**：`1.6.46` 在请求 `list` 时额外附带 `postPreview: "1"`（支持文章预览卡片渲染），响应新增 `nextCursor` 游标字段。

```json
{
  "tab": 0,
  "cursor": "",
  "keyword": "",
  "size": 20,
  "excludeCommunity": false,
  "postPreview": "1"
}
```

### 4.2 获取湖畔卡片详情

```http
POST /v1/lakeside/detail
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "id": "12345",
  "lakeId": "12345"
}
```

**响应体 `data` 核心字段**：包含卡片主体 `id`、`type`、`source`、`content`、`publisher`、`publishTime`，以及审核状态扩展字段：
- `isPublished` (`bool`)：是否已上架展示
- `reviewStatus` (`int`/`string`)：审核状态
- `reviewId` (`string`)：当前审核单 ID
- `rejectReason` (`string`)：审核驳回原因

### 4.3 获取我的湖畔卡片（已发布 / 审核中 / 草稿箱）

```http
POST /v1/lakeside/mine
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "tab": 0,
  "page": 1,
  "size": 50
}
```

**响应体**：`data` 包含 `list`（卡片数组，含 `reviewStatus`、`reviewId`、`rejectReason`、`isPublished`）与 `hasMore` (`bool`)。

### 4.4 发布湖畔卡片 / 保存草稿

- **正式提交发布**：`POST /v1/lakeside/publish`
- **保存至草稿箱**：`POST /v1/lakeside/save-draft`

**请求体**：

```json
{
  "id": "",
  "lakeId": "",
  "type": 1,
  "sourceId": "979377289",
  "content": {
    "caption": "卡片一句话推荐语",
    "coverMode": 1,
    "name": "产品或应用名称（产品类卡片使用）",
    "introduction": "简短介绍",
    "about": "详细介绍",
    "description": "补充描述",
    "url": "https://example.com",
    "intent": "yunhu://...",
    "icon": "https://chat-img.jwznb.com/...",
    "banner": "https://chat-img.jwznb.com/...",
    "screenshots": [
      "https://chat-img.jwznb.com/..."
    ]
  }
}
```

> **说明**：编辑已有卡片或草稿时传入对应 `id` / `lakeId`；新建时留空或不传。`coverMode`：`1` 为带封面/文本封面，`2` 为无封面标题。

### 4.5 撤回审核 / 下架卡片 / 删除草稿

| 功能 | 方法与路径 | 请求体 JSON | 说明 |
| :--- | :--- | :--- | :--- |
| 撤回审核 | `POST /v1/lakeside/cancel-review` | `{"id": "<lakeId>", "lakeId": "<lakeId>", "reviewId": "<reviewId>"}` | 撤回后可在草稿箱继续编辑；若存在已上架版本会继续展示 |
| 下架卡片 | `POST /v1/lakeside/withdraw` | `{"id": "<lakeId>", "lakeId": "<lakeId>"}` | 卡片从湖畔首页移除，内容保留在草稿箱 |
| 删除草稿/卡片 | `POST /v1/lakeside/delete-draft` | `{"id": "<lakeId>", "lakeId": "<lakeId>"}` | 彻底删除卡片及其草稿，不可恢复 |

### 4.6 获取可投递到湖畔的数据源列表

发卡前用于选择用户拥有的群聊、社区“吧”或帖子：

| 数据源类型 | 方法与路径 | 请求体 JSON | 响应 `data` 字段 |
| :--- | :--- | :--- | :--- |
| 自有群聊列表 | `POST /v1/lakeside/owned-groups` | `{"page": 1, "size": 20}` | `{"list": [...], "hasMore": false}` |
| 社区“吧”列表 | `POST /v1/lakeside/ba` | `{"page": 1, "size": 20}` | `{"list": [...], "hasMore": false}` |
| 社区文章列表 | `POST /v1/lakeside/posts` | `{"page": 1, "size": 20}` | `{"list": [...], "hasMore": false}` |

### 4.7 湖畔发布者屏蔽与黑名单管理

| 功能 | 方法与路径 | 请求体 JSON | 响应说明 |
| :--- | :--- | :--- | :--- |
| 屏蔽某发布者 | `POST /v1/lakeside/block` | `{"publisherId": "123456", "id": "<lakeId>", "lakeId": "<lakeId>"}` | `{"code": 1, "msg": "success"}` |
| 解除屏蔽发布者 | `POST /v1/lakeside/unblock` | `{"publisherId": "123456"}` | `{"code": 1, "msg": "success"}` |
| 获取已屏蔽列表 | `POST /v1/lakeside/black-list` | `{"page": 1, "size": 20}` | `data: {"list": [...], "hasMore": false}` |

---

## 5. AI Token 算力商品、订单与消耗记录 API (`/v1/token/*`)

`v1.6.46` 新增完整的 AI Token 余额（见 `User` Protobuf 新增 `tokenCount` 字段）、充值套餐与消耗流水模块（`yhchatAPI` 完全未收录）。

### 5.1 获取 Token 充值商品列表

```http
POST /v1/token/token-product-list
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "platform": "android"
}
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "list": [
      {
        "id": 1,
        "name": "100万 Token",
        "description": "用于AI对话、图片生成等功能",
        "count": 1000000,
        "price": 9.9,
        "priceOriginal": 19.9
      }
    ]
  }
}
```

### 5.2 获取 Token 收支/消耗记录

```http
POST /v1/token/token-record-list
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "page": 1,
  "size": 20
}
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "tokenRecord": [
      {
        "reason": "AI对话消耗",
        "changeCount": -1250,
        "createTime": 1767225600
      }
    ]
  }
}
```

### 5.3 创建 Token 充值订单与微信支付下单

#### (1) 创建订单

```http
POST /v1/token/order-create
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"id": 1}`（商品 `id`）  
**响应体**：`{"code": 1, "data": {"id": "ORDER_NO_123456"}, "msg": "success"}`

#### (2) 获取微信支付预付单

```http
POST /v1/token/weixinpay
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "orderNo": "ORDER_NO_123456",
  "amount": 9.9,
  "description": "云湖-Token-100万 Token"
}
```

**响应体 `data`**：返回标准微信 SDK 拉起参数 `partnerId`、`prepayId`、`packageValue`、`nonceStr`、`timeStamp`、`paySign`。

#### (3) 更新与核验 Token 订单状态

- **修改订单状态**：`POST /v1/token/order-edit`，请求体 `{"orderId": "ORDER_NO_123456", "orderStatus": 1}`
- **校验订单支付凭证**：`POST /v1/token/order-check`，请求体 `{"orderId": "ORDER_NO_123456", "verificationData": "..."}`，响应 `data.checkStatus`。

---

## 6. 青少年模式 API (`/v1/teenage/*`)

`v1.6.46` 新增青少年模式开关接口（密码必须满足正则 `^\d{4}$`，即 4 位纯数字）。

### 6.1 开启青少年模式并设置密码

```http
POST /v1/teenage/save
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"password": "1234"}`  
**响应体**：`{"code": 1, "msg": "success"}`

### 6.2 验证密码并关闭青少年模式

```http
POST /v1/teenage/check
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"password": "1234"}`  
**响应体**：`{"code": 1, "msg": "success"}`

---

## 7. 用户邀请裂变与公测进度排行 API (`/v1/user/invite/*`)

`v1.6.46` 新增公测阶段目标人数进度、邀请排行榜及邀请码管理模块（共 5 个接口）。

### 7.1 获取公测阶段全站进度

```http
POST /v1/user/invite/invite-progress
token: <USER_TOKEN>
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "currentNumberTotal": 85000,
    "targetNumberTotal": 100000,
    "currentNumberDay": 520,
    "targetNumberDay": 1000
  }
}
```

### 7.2 获取邀请排行榜（周榜 / 月榜 / 总榜）

```http
POST /v1/user/invite/invite-rank
token: <USER_TOKEN>
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "weekRes": [],
    "monthRes": [],
    "totalRes": []
  }
}
```

### 7.3 获取我的邀请记录列表

```http
POST /v1/user/invite/invite-list
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"page": 1, "size": 20}`  
**响应体**：`{"code": 1, "data": {"list": [], "total": 0}, "msg": "success"}`

### 7.4 填写/绑定好友邀请码

```http
POST /v1/user/invite/invite-user
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"inviteCode": "ABCD12"}`  
**响应体**：`{"code": 1, "msg": "success"}`

### 7.5 自定义修改我的邀请码

```http
POST /v1/user/invite/change-user-invite-code
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"code": "MYCODE"}`  
**响应体**：`{"code": 1, "msg": "success"}`

---

## 8. 消息模块新增 API (`/v1/msg/*`)

### 8.1 按游标增量拉取会话消息变更事件（撤回/编辑同步）

第三方客户端在断线重连或打开历史缓存会话时，无需全量重拉消息，可通过此接口按 `cursorId` 增量同步撤回、编辑等变更事件：

```http
POST /v1/msg/list-message-by-update
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "chatId": "979377289",
  "chatType": 2,
  "cursorId": 0,
  "size": 100
}
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "events": [
      {
        "id": 1052,
        "msgId": "6f8a9b2c3d4e5f...",
        "eventType": 1,
        "eventTime": 1767225600000
      }
    ],
    "nextCursorId": 1052,
    "hasMore": false
  }
}
```

> **调用建议**：客户端本地按会话持久化 `nextCursorId`（官方键名为 `message_recall_cursor_<account>_<chatType>_<chatId>`）。当 `hasMore == true` 时继续携带 `nextCursorId` 分页拉取。

### 8.2 清空会话聊天记录

```http
POST /v1/msg/clean
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "chatId": "1234567",
  "chatType": 1
}
```

---

## 9. 群聊管理、群消息屏蔽与群标签新增 API (`/v1/group/*`, `/v1/group-tag/*`)

### 9.1 群内成员消息屏蔽（个人视图级屏蔽）

屏蔽后当前用户在所有群聊中不再看到该成员发送的消息（私聊不受影响）。

#### (1) 获取已屏蔽的群成员列表

```http
POST /v1/group/message-blocks
token: <USER_TOKEN>
Content-Type: application/json
```

**响应体**：

```json
{
  "code": 1,
  "msg": "success",
  "data": {
    "list": [
      {
        "senderId": "7654321",
        "nickname": "被屏蔽用户昵称"
      }
    ]
  }
}
```

#### (2) 屏蔽 / 解除屏蔽指定成员的群消息

```http
POST /v1/group/set-message-block
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "senderId": "7654321",
  "blocked": true
}
```

- `blocked`：`true` 为屏蔽，`false` 为解除屏蔽。

### 9.2 获取群管理员列表 (Protobuf)

```http
POST /v1/group/list-manage
token: <USER_TOKEN>
Content-Type: application/x-protobuf
```

- **请求 Protobuf**：`GroupMemberListRequest`（见第 17 节，`group_id` 必填，`pagination` 可选）
- **响应 Protobuf**：`GroupMemberListResponse`（返回 `members` 管理员列表与 `members_total`）

### 9.3 设置 / 移除群管理员

```http
POST /v1/group/manage-setting
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "groupId": "979377289",
  "userId": "7654321",
  "userLevel": 2
}
```

> `userLevel`：设置或移除管理员权限等级（仅群主可调用）。

### 9.4 转让群主身份

```http
POST /v1/group/transfer-group
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "groupId": "979377289",
  "userId": "7654321"
}
```

### 9.5 切换群聊是否允许加入群推荐

```http
POST /v1/group/recommend/switch
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "groupId": "979377289",
  "hide": 0
}
```

- `hide`：`0` 允许加入群推荐，`1` 隐藏（不加入群推荐）。

### 9.6 检查群主是否为 VIP

用于判断群云盘单文件大小上限、群口令等群主 VIP 权益：

```http
POST /v1/group/check-master-is-vip
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"groupId": "979377289"}`

### 9.7 获取群商城入口状态（补全 `yhchatAPI` 缺失路径）

`yhchatAPI` 的 `group.md` 中遗漏了该接口路径，完整地址为：

```http
POST /v1/group/shop-entry-status
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"groupId": "979377289"}`  
**响应体**：`{"code": 1, "data": {"entryPosition": 0}, "msg": "success"}`（`0`-关闭，`1`-功能面板，`2`-悬浮）

### 9.8 群内机器人指令权限与排序管理

#### (1) 设置群内某条指令的可用权限

```http
POST /v1/group/instruction-setting
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "groupId": "979377289",
  "instructionId": 10086,
  "auth": 0
}
```

- 权限级别对应客户端选项：`所有人可用`、`所有人禁用`、`群主可用`、`群主管理员可用`。

#### (2) 调整群内指令排序

```http
POST /v1/group/instruction-sort
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "groupId": "979377289",
  "sort": [
    { "instructionId": 10086, "sort": 1 },
    { "instructionId": 10087, "sort": 2 }
  ]
}
```

### 9.9 群标签组排序

```http
POST /v1/group-tag/sort
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "groupId": "979377289",
  "sort": [
    { "tagId": 12, "sort": 1 },
    { "tagId": 15, "sort": 2 }
  ]
}
```

---

## 10. 机器人、大模型/MCP、快捷菜单与指令更新 API (`/v1/bot/*`, `/v1/menu/*`, `/v1/instruction/*`)

### 10.1 保存大模型机器人与 MCP 配置 (`/v1/bot/llm/llm-save`)

`v1.6.46` 支持将机器人配置为官方大模型或自定义 OpenAI 兼容接口，并直接挂载 MCP 服务与变量：

```http
POST /v1/bot/llm/llm-save
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "botId": "39182731",
  "isBigModel": 1,
  "llmId": 0,
  "llmName": "自定义",
  "llmModelName": "deepseek-chat",
  "llmBaseUrl": "https://api.deepseek.com/v1",
  "key": "sk-xxxxxxxxxxxxxxxx",
  "prompt": "你是一个乐于助人的群助手。",
  "paramJson": "{\"temperature\":0.7}",
  "mcpJson": "{\"mcpServers\":{}}",
  "isNeedReply": 1,
  "historyCount": 10
}
```

- `historyCount`：上下文历史记录条数，最大值为 `20`。
- `llmName` 为 `"自定义"` 时，`llmBaseUrl` 必填。

### 10.2 添加机器人前查询机器人信息 (Protobuf)

```http
POST /v1/bot/add-friend-bot-info
token: <USER_TOKEN>
Content-Type: application/x-protobuf
```

- **请求 Protobuf**：`BotInfoRequest { RequestHeader header = 1; string bot_id = 2; }`
- **响应 Protobuf**：`BotInfoResponse { ResponseHeader header = 1; Bot bot = 2; }`

### 10.3 编辑机器人资料与进群权限 (Protobuf)

```http
POST /v1/bot/edit-bot
token: <USER_TOKEN>
Content-Type: application/x-protobuf
```

- **请求 Protobuf**：`BotEditRequest`（完整定义见第 17 节，支持修改 `nickname`、`introduction`、`avatar_url`、`private`、`always_agree` 自动进群、`group_limit` 限制进群）
- **响应 Protobuf**：`ThinResponse { ResponseHeader header = 1; }`

### 10.4 停用 / 恢复机器人 (Protobuf)

```http
POST /v1/bot/stop-bot
token: <USER_TOKEN>
Content-Type: application/x-protobuf
```

- **请求 Protobuf**：`BotStopRequest { RequestHeader header = 1; string bot_id = 2; int64 is_stop = 3; }`（`is_stop`：`1` 停用，`0` 恢复启用）
- **响应 Protobuf**：`ThinResponse { ResponseHeader header = 1; }`

### 10.5 机器人快捷菜单完整 CRUD 与排序 (`/v1/menu/*`)

现有 `yhchatAPI` 仅收录了触发事件 `/v1/menu/event`。`v1.6.46` 完整包含菜单增删改查与排序：

#### (1) 获取机器人快捷菜单列表（支持 JSON 与 Protobuf 双协议）

- **JSON 方式**：
  ```http
  POST /v1/menu/list
  token: <USER_TOKEN>
  Content-Type: application/json

  {"botId": "39182731"}
  ```
- **Protobuf 方式**：`Content-Type: application/x-protobuf`，请求 `MenuListRequest`，响应 `MenuListResponse`（见第 17 节）。

#### (2) 创建快捷菜单

```http
POST /v1/menu/create
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "botId": "39182731",
  "name": "城市切换",
  "type": 3,
  "action": 1,
  "param": "北京#上海#广州"
}
```

- `type`（菜单类型）：`1`-普通按钮，`2`-选中开关按钮，`3`-下拉选择（多个选项使用 `#` 分隔，如 `北京#上海`）。
- `action`（按钮动作）：如触发回调事件或跳转链接（跳转链接时 `param` 填写 URL）。

#### (3) 编辑快捷菜单

```http
POST /v1/menu/edit
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "id": 123,
  "name": "城市切换",
  "type": 3,
  "action": 1,
  "param": "北京#上海#深圳"
}
```

#### (4) 删除快捷菜单

```http
POST /v1/menu/delete
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"id": 123}`

#### (5) 批量调整快捷菜单排序

```http
POST /v1/menu/sort-change
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：传菜单排序数组（含 `id` 与 `sort` 序号），例如：`[{"id": 123, "sort": 1}, {"id": 124, "sort": 2}]`。

### 10.6 批量调整机器人指令排序

```http
POST /v1/instruction/sort-change
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：传指令排序数组（含 `id` 与 `sort` 序号），例如：`[{"id": 456, "sort": 1}, {"id": 457, "sort": 2}]`。

---

## 11. 云盘秒传预检、WebDAV 挂载加密列表与表情上传凭证

### 11.1 群云盘文件 MD5 存在性预检（秒传检查）

上传文件到群云盘（`/v1/disk/upload-file`）前调用，判断是否已存在于对象存储中：

```http
POST /v1/disk/file-exist-check
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "fileMd5": "e10adc3949ba59abbe56e057f20f883e"
}
```

**响应体**：若已存在，`data` 返回对应的 `fileEtag` 与 `qiniuKey`，可直接复用免重复上传。

### 11.2 获取群 WebDAV 挂载列表（含传输层混合加密说明）

现有 `yhchatAPI` 仅收录了 `create` 和 `delete`，`1.6.46` 包含完整的 `list` 与 `edit`：

```http
POST /v1/mount-setting/list
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "groupId": "979377289",
  "encryptKey": "<RSA公钥加密后的Base64随机AES密钥>",
  "encryptIv": "<RSA公钥加密后的Base64随机IV>"
}
```

**加解密机制说明（供第三方直接实现）**：
1. 客户端随机生成对称 AES 密钥与 IV，使用客户端内置 RSA 公钥（`assets/flutter_assets/key/apps_public.pem`）加密后分别填入 `encryptKey` 与 `encryptIv`。
2. 服务端返回 `data.list`，其中每项包含 `id`、`groupId`、`mountName`、`webdavUrl`、`webdavUserName`、`webdavPassword`、`webdavRootPath`。
3. 响应中的 `webdavPassword` 由服务端使用上述随机 AES 密钥（`AES/CBC/PKCS7Padding`）加密返回，客户端用本地生成的明文 AES Key + IV 解密即可拿到 WebDAV 密码。

### 11.3 编辑群 WebDAV 挂载配置

```http
POST /v1/mount-setting/edit
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "id": 123,
  "mountName": "群共享NAS",
  "webdavUrl": "https://dav.example.com",
  "webdavUserName": "yunhu",
  "webdavPassword": "secret_password",
  "webdavRootPath": "/share"
}
```

### 11.4 获取表情包图片上传七牛云 Token

用于向自定义表情包添加表情（`/v1/sticker/add-sticker`，单包上限 200 个，存储前缀 `sticker/`）：

```http
GET /v1/misc/qiniu-token-sticker
token: <USER_TOKEN>
```

**响应体**：`{"code": 1, "data": {"token": "<QINIU_UPTOKEN>"}, "msg": "success"}`

---

## 12. 用户账号、通知配置、内测申请与好友黑名单/分享

### 12.1 手机号验证码注册

```http
POST /v1/user/verification-register
Content-Type: application/json
```

**请求体**：

```json
{
  "mobile": "13800138000",
  "captcha": "123456",
  "deviceId": "my_device_01",
  "platform": "android",
  "nickname": "新用户昵称",
  "inviteCode": ""
}
```

### 12.2 极光运营商一键登录

```http
POST /v1/user/jverify-login
Content-Type: application/json
```

**请求体**：

```json
{
  "operator": "CM",
  "token": "<JVerify_LoginToken>",
  "deviceId": "my_device_01",
  "platform": "android"
}
```

### 12.3 查询与更新细分消息通知配置

`v1.6.46` 将私聊、群聊、机器人的声音和震动开关拆分并同步至云端：

#### (1) 查询消息通知配置

```http
POST /v1/user/msg-notice-config-info
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"platform": "android", "deviceId": "my_device_01"}`  
**响应体 `data`**：包含 `messageLocalNotice`、`userSound`、`userVibrate`、`groupSound`、`groupVibrate`、`botSound`、`botVibrate`。

#### (2) 更新消息通知配置

```http
POST /v1/user/msg-notice-config-update
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "platform": "android",
  "deviceId": "my_device_01",
  "messageLocalNotice": 1,
  "userSound": 1,
  "userVibrate": 1,
  "groupSound": 1,
  "groupVibrate": 0,
  "botSound": 1,
  "botVibrate": 0
}
```

### 12.4 推送通知点击回执上报

```http
POST /v1/user/notification-open
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：`{"batchId": "<推送携带的notificationBatchId>"}`

### 12.5 提交内测资格申请 (`/v1/beta/apply`)

现有 `yhchatAPI` 仅收录 `/v1/beta/info`，`1.6.46` 新增提交内测申请（需连续在线满 7 天）：

```http
POST /v1/beta/apply
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "age": "20",
  "device": "Pixel 9 Pro / Windows 11",
  "why": "希望体验并反馈云湖新功能"
}
```

### 12.6 设置好友黑名单与分享名片

#### (1) 加入 / 移出好友黑名单

```http
POST /v1/friend/set-black-list
token: <USER_TOKEN>
Content-Type: application/json
```

**请求体**：

```json
{
  "chatId": "7654321",
  "blackList": 1
}
```

- `blackList`：`1` 拉黑，`0` 取消拉黑。

#### (2) 分享好友/群聊/机器人名片给多个会话

```http
POST /v1/friend/share
token: <USER_TOKEN>
Device-Id: u:550e8400-e29b-41d4-a716-446655440000
Content-Type: application/json
```

**请求体**（单次最多选择 10 个接收会话）：

```json
{
  "chatId": "39182731",
  "chatType": 3,
  "receive": [
    { "chatId": "979377289", "chatType": 2 },
    { "chatId": "7654321", "chatType": 1 }
  ]
}
```

### 12.7 其他客户端内部/超管接口（参考）

| 接口路径 | 方法 | 请求字段 | 用途说明 |
| :--- | :---: | :--- | :--- |
| `/v1/user/super-admin-ban` | `POST` | `{"chatId": "...", "chatType": 1}` | 官方超级管理员永久封禁账号接口（普通账号无权限） |
| `/v1/user/ad-code` | `POST` | `{"id": ..., "typ": ...}` | 获取广告位 `androidCode` / `iosCode` |
| `/v1/user/save-ad-fill2` | `POST` | `{"data": "...", "iv": "..."}` | 激励广告填充与竞价日志加密上报 |
| `/v1/user/check-version` | `POST` | `{"deviceId": "...", "conf": "...", "key": "...", "iv": "..."}` | 客户端环境配置加密校验 |

---

## 13. 社区帖子与评论管理新增 API (`/v1/community/*`)

对比 `yhchatAPI` 的 `community.md`，`v1.6.46` 新增或补全了以下 7 个社区核心操作接口：

| 功能 | 方法与路径 | 请求体 JSON | 说明 |
| :--- | :--- | :--- | :--- |
| 取消吧与群聊关联 | `POST /v1/community/ba/relate-group-cancel` | `{"baId": 41, "groupId": "979377289"}` | 解除社区“吧”绑定的群聊 |
| 评论点赞 / 取消点赞 | `POST /v1/community/comment/comment-like` | `{"id": 98765}` | `id` 为评论 ID |
| 获取楼中楼回复列表 | `POST /v1/community/comment/comment-reply-list` | `{"commentId": 98765, "page": 1, "size": 10}` | 分页拉取某条根评论下的子回复 |
| 删除评论 | `POST /v1/community/comment/delete` | `{"commentId": 98765}` | 删除自己的评论或吧主删评 |
| 获取我收藏的文章列表 | `POST /v1/community/posts/post-collect-list` | `{"page": 1, "size": 20}` | 分页获取收藏夹帖子 |
| 转发社区文章到会话 | `POST /v1/community/posts/post-forward` | `{"postId": 111, "receive": [{"chatId": "979377289", "chatType": 2}]}` | 需携带 `Device-Id` 请求头，最多 10 个目标会话 |
| 移动文章到其他吧 | `POST /v1/community/posts/post-move` | `{"id": 111, "baId": 42}` | 将帖子 `id` 迁移至目标 `baId` |

---

## 14. 金币商城订单、广告任务与 VIP 支付订单 API (`/v1/coin/*`, `/v1/vip/*`)

### 14.1 金币商城兑换与广告任务 (`/v1/coin/*`)

| 功能 | 方法与路径 | 请求体 JSON | 响应与说明 |
| :--- | :--- | :--- | :--- |
| 创建金币兑换订单 | `POST /v1/coin/shop/order-create` | `{"productId": 101, "price": 500}` | VIP 用户可传 `priceVip` 对应优惠价 |
| 获取金币兑换记录 | `POST /v1/coin/shop/order-list` | `{"page": 1, "size": 50}` | 返回商品名称 `productName`、`productImages`、`price`、`payTime` |
| 观看激励视频领金币 | `POST /v1/coin/task/watch-ads` | `{}` | 每日最多 5 次（前 4 次各 +2 金币，第 5 次 +5 金币） |

### 14.2 VIP 会员下单与支付核验 (`/v1/vip/*`)

现有 `yhchatAPI` 仅收录 `vip-product-list` 与 `vip-benefits-list`，`1.6.46` 完整包含支付闭环接口：

| 功能 | 方法与路径 | 请求体 JSON | 响应 `data` 说明 |
| :--- | :--- | :--- | :--- |
| 创建 VIP 订单 | `POST /v1/vip/order-create` | `{"id": 1, "payChannel": "alipay"}` | `payChannel` 可选 `"alipay"` / `"weixinpay"` 等，返回订单号 `data.id` |
| 支付宝拉起参数 | `POST /v1/vip/alipay` | `{"orderNo": "...", "amount": 10, "description": "云湖-VIP月付-1个月"}` | 返回支付宝客户端 `data.orderInfo` 签名串 |
| 微信支付拉起参数 | `POST /v1/vip/weixinpay` | `{"orderNo": "...", "amount": 10, "description": "云湖-VIP月付-1个月"}` | 返回 `partnerId`、`prepayId`、`packageValue`、`nonceStr`、`timeStamp`、`paySign` |
| 更新订单状态 | `POST /v1/vip/order-edit` | `{"orderId": "...", "orderStatus": 1}` | 客户端支付回调后同步订单状态 |
| 校验支付结果 | `POST /v1/vip/order-check` | `{"orderId": "...", "verificationData": "..."}` | 返回 `data.checkStatus` |

---

## 15. WebRTC P2P 文件直传与 LiveKit 音视频通话补全 API (`/v1/file/*`, `/v1/live/*`)

### 15.1 WebRTC P2P 好友在线文件直传信令 (`/v1/file/*`)

配合 WebSocket `file_send_message` 事件与 `turn:coturn.jwznb.com:3478?transport=udp` 使用（均需携带 `token` 与 `Device-Id` 头）：

| 功能 | 方法与路径 | 请求体 JSON |
| :--- | :--- | :--- |
| 发送 WebRTC Answer | `POST /v1/file/answer` | `{"deviceId": "...", "userId": "<对方UID>", "sessionId": "<会话ID>", "description": {"type": "answer", "sdp": "...", "fileProtocol": 1}}` |
| 发送 ICE Candidate | `POST /v1/file/candidate` | `{"deviceId": "...", "userId": "<对方UID>", "data": {"did": "...", "sdpMid": "0", "sdpMLineIndex": 0, "candidate": "..."}}` |
| 断开文件传输连接 | `POST /v1/file/disconnect` | `{"deviceId": "...", "userId": "<对方UID>", "sessionId": "<会话ID>"}` |

### 15.2 LiveKit 语音/视频通话控制信令 (`/v1/live/*`)

媒体流通过返回的 `joinToken` 连接 `wss://livekit.jwznb.com`，房间呼叫与状态同步通过以下 REST 接口完成：

| 功能 | 方法与路径 | 请求体 JSON | 说明 |
| :--- | :--- | :--- | :--- |
| 加入通话房间 | `POST /v1/live/join` | `{"roomId": "...", "selfId": "<当前UID>", "rtcDescription": {"type": "answer", "sdp": "..."}}` | 需带 `Device-Id` 头；群通话也可返回 `data.joinToken` |
| 邀请成员加入多人通话 | `POST /v1/live/invite` | `{"roomId": "...", "userIds": "1001#1002"}` | 需带 `Device-Id` 头；单次最多选择 5 人，`userIds` 以 `#` 拼接 |
| 拒接来电 | `POST /v1/live/refuse` | `{"roomId": "..."}` | 需带 `Device-Id` 头 |
| 主叫取消呼叫 | `POST /v1/live/cancel` | `{"roomId": "..."}` | 对方未接听前主动挂断取消 |
| 占线忙线反馈 | `POST /v1/live/busy` | `{"roomId": "..."}` | 当前已在其他通话中自动回复忙线 |
| 通话连接失败上报 | `POST /v1/live/failed` | `{"roomId": "..."}` | WebRTC / LiveKit 建连异常时通知对端 |

---

## 16. WebSocket 实时协议新增 `cmd` 与机器人长连接订阅

### 16.1 机器人事件订阅 WebSocket 长连接（重大新增）

现有 `yhchatAPI` 的机器人文档仅记载了 HTTP Webhook 推送方式。`v1.6.46` 机器人管理后台正式支持**「使用长连接接收事件」**，开发者无需公网服务器即可接收所有机器人订阅事件：

- **WebSocket 连接地址**：
  ```text
  wss://ws.jwzhd.com/subscribe?token=<BOT_TOKEN>
  ```
- **前提配置**：在客户端「机器人设置 -> 事件订阅 -> 订阅方式」中切换为**「使用长连接接收事件」**，并勾选需要订阅的事件（`message.receive.normal`、`message.receive.instruction`、`group.join`、`group.leave`、`bot.followed`、`bot.unfollowed`、`bot.setting`、`button.report.inline`、`bot.shortcut.menu`、`a2ui.button.report`）。
- **下发数据格式**：与 HTTP Webhook 事件订阅保持一致的 JSON 事件负载（包含 `version: "1.0"`、`header` 与 `event` 对象）。

### 16.2 客户端 IM WebSocket (`wss://chat-ws-go.jwzhd.com/ws`) 新增命令字

在 `v1.6.46` 的 WebSocket 消息分发器中，除 `yhchatAPI` 已记录的命令外，新增/细分了以下服务端下发 `header.cmd`：

| `header.cmd` 值 | 触发场景与处理说明 |
| :--- | :--- |
| `bot_board_message_dismiss` | **取消/关闭机器人看板推送**（对应 `BotBoardMessage` 结构，收到后客户端应移除对应会话顶部看板） |
| `group_blocks_changed` | **群成员消息屏蔽列表变更通知**（多端同步触发，收到后重新调用 `POST /v1/group/message-blocks` 刷新屏蔽名单） |
| `blocked_message` | 消息被拒收/拉黑拦截提示事件 |
| `live_video_user_handle` | 多端登录时，其他设备已接听/拒接来电同步通知（当前设备收到后应停止响铃并关闭来电弹窗） |
| `invite_apply` / `agree_invite_apply` / `complete_apply` | 好友/进群邀请申请、同意申请与完成申请实时通知 |
| `login_ack` / `login_success` / `login_result` | WebSocket 登录握手确认帧兼容响应码 |

此外，客户端上行发送正在输入/草稿同步 `cmd: "inputInfo"` 时，`data` 字段包含：`{"chatId": "...", "input": "...", "deviceId": "..."}`。

---

## 17. Protobuf (`full.proto`) 新增 Message 与字段增量定义

以下 `proto3` 定义提取自 `yunhu-1.6.46.apk` 内置 `BuilderInfo` 元数据，可直接合并至第三方客户端 `.proto` 工程中编译使用：

```protobuf
syntax = "proto3";

package yhchat;

// ==================== 通用头部与分页 ====================

message RequestHeader {
  int64 req_id = 1;
  int64 user_id = 2;
}

message RequestPagination {
  int32 size = 1;
  int32 page = 2;
}

message ResponseHeader {
  int64 track_id = 1;
  int32 code = 2;
  string message = 3;
}

message ThinResponse {
  ResponseHeader header = 1;
}

// ==================== 机器人新增请求/响应与增量字段 ====================

// 对应 POST /v1/bot/edit-bot (响应 ThinResponse)
message BotEditRequest {
  RequestHeader header = 1;
  string bot_id = 2;
  string nickname = 3;
  string introduction = 4;
  string avatar_url = 5;
  int32 private = 6;       // 0-公开, 1-私有
  int64 always_agree = 7;  // 自动进群: 0-关闭, 1-开启
  int64 group_limit = 8;   // 限制进群: 0-关闭, 1-开启
}

// 对应 POST /v1/bot/stop-bot (响应 ThinResponse)
message BotStopRequest {
  RequestHeader header = 1;
  string bot_id = 2;
  int64 is_stop = 3;       // 0-恢复启用, 1-停用机器人
}

// Bot 实体完整字段（新增 20:group_limit, 21:is_big_model, 22:ban_reason）
message Bot {
  string bot_id = 1;
  string bot_name = 2;
  int64 bot_name_id = 3;
  string bot_avatar = 4;
  int64 bot_avatar_id = 5;
  string bot_description = 6;
  string create_by = 7;
  int64 create_time = 8;
  int64 headcount = 9;
  int32 private = 10;
  int64 is_stop = 11;
  string setting_json = 12;
  int64 always_agree = 13;
  int32 type = 14;
  int32 no_notify = 15;
  int64 ban_id = 16;
  int64 ban_end_time = 17;
  int64 is_sticky = 18;
  int64 del_flag = 19;
  int64 group_limit = 20;   // [1.6.46] 限制进群
  int64 is_big_model = 21;  // [1.6.46] 是否为大模型机器人
  string ban_reason = 22;   // [1.6.46] 封禁原因
}

// ==================== 快捷菜单 Protobuf 协议 ====================

message Menu {
  int64 id = 1;
  string bot_id = 2;
  string menu_id = 3;
  string name = 4;
  string param = 5;
  int32 menu_type = 6;      // 1-普通按钮, 2-选中按钮, 3-下拉选择
  int64 create_time = 7;
  int64 sort = 8;
  int64 hidden = 9;
  int32 menu_action = 10;
  string status = 99;
}

// 对应 POST /v1/menu/list
message MenuListRequest {
  RequestHeader header = 1;
  RequestPagination pagination = 2;
  string bot_id = 3;
}

message MenuListResponse {
  ResponseHeader header = 1;
  repeated Menu menus = 2;
}

// ==================== 群聊与管理员列表新增/增量字段 ====================

// 对应 POST /v1/group/list-manage 与 POST /v1/group/list-member
message GroupMemberListRequest {
  RequestHeader header = 1;
  RequestPagination pagination = 2;
  string group_id = 3;
  string member_name = 4;
}

message GroupMemberListResponse {
  ResponseHeader header = 1;
  repeated GroupMember members = 2;
  int64 members_total = 3;
}

message GroupMember {
  string group_id = 1;
  User1 user = 2;
  int32 user_level = 3;
  int64 gag = 4;
  int64 is_gagging = 5;
}

// Group 实体增量字段（重点关注 31..35）
message Group {
  string group_id = 1;
  string name = 2;
  string avatar_url = 3;
  int64 avatar_id = 4;
  string introduction = 5;
  int64 headcount = 6;
  string create_by = 7;
  int64 always_agree = 8;
  int64 my_level = 9;
  int64 read_history = 10;
  string category = 11;
  int64 category_id = 12;
  int32 private = 13;
  int32 no_notify = 14;
  int64 ba_id = 15;
  string ba_name = 16;
  int64 ban_id = 17;
  int64 ban_end_time = 18;
  int64 is_sticky = 19;
  repeated string admins = 20;
  int64 gag = 21;
  string msg_type_limit = 22;
  string master_id = 23;
  int64 is_recommend = 24;
  int64 is_gagging = 25;
  repeated string tags = 26;
  repeated TagGroup tag_groups = 27;
  string my_group_nickname = 28;
  string keyword = 29;
  int64 hide_member = 30;
  int64 block_friends = 31;                  // [1.6.46] 禁止群成员互加好友
  int64 auto_delete_message = 32;            // 自动销毁消息天数
  int64 stop_member_upload_group_file = 33;  // 禁止群成员上传群云盘
  string ban_reason = 34;                    // [1.6.46] 群封禁原因
  bool is_joined = 35;                       // [1.6.46] 当前用户是否已加入该群
}

message TagGroup {
  int64 id = 1;
  string group_id = 2;
  string tag = 3;
  string color = 4;
}

// GroupEditRequest 新增 12:block_friends
message GroupEditRequest {
  RequestHeader header = 1;
  string chat_id = 2;
  string name = 3;
  string introduction = 4;
  string avatar_url = 5;
  int64 always_agree = 6;
  int64 read_history = 7;
  string category = 8;
  int64 category_id = 9;
  int32 private = 10;
  int64 hide_member = 11;
  int64 block_friends = 12; // [1.6.46] 禁止群内加好友
}

// ==================== 用户与在线设备新增字段 ====================

// 当前登录用户信息（POST /v1/user/info），新增 12:invite_code, 13:token_count
message User {
  string user_id = 1;
  string nickname = 2;
  int64 nickname_id = 3;
  string avatar_url = 4;
  int64 avatar_id = 5;
  string phone = 6;
  string email = 7;
  double gold_coin_amount = 8;
  int64 is_vip = 9;
  int64 vip_end_time = 10;
  int64 vip_status = 11;
  string invite_code = 12;  // [1.6.46] 我的邀请码
  double token_count = 13;  // [1.6.46] 剩余 AI Token 数量
}

message User1 {
  string user_id = 1;
  string nickname = 2;
  int64 nickname_id = 3;
  string avatar_url = 4;
  int64 avatar_id = 5;
  int64 is_vip = 6;
}

// 对应 POST /v1/user/clients 获取当前账号在线设备列表
message WSUserLoginData {
  string user_id = 1;
  string token = 2;
  string platform = 3;
  string device_id = 4;
  int64 login_time = 5;
}

message UserClientsResponse {
  ResponseHeader header = 1;
  repeated WSUserLoginData ws_user_login_data = 2;
}

// ==================== 消息内容与列表新增字段 ====================

// Content 新增 35:menu, 36:llm_params, 37:tip
message Content {
  string text = 1;
  string buttons = 2;
  string image_url = 3;
  string file_name = 4;
  string file_url = 5;
  repeated string at = 6;
  string form_json = 7;
  string parent = 8;
  string image_name = 9;
  string post_id = 10;
  string post_title = 11;
  string post_content = 12;
  string post_content_type = 13;
  repeated string post_image_url = 14;
  string expression_id = 15;
  string parent_img_url = 16;
  string parent_img_name = 17;
  int64 file_size = 18;
  string video_url = 19;
  int64 video_duration = 20;
  string audio_url = 21;
  int64 audio_duration = 22;
  string parent_video_url = 23;
  int64 parent_video_duration = 24;
  int64 sticker_id = 25;
  int64 sticker_pack_id = 26;
  string live_join_token = 27;
  repeated string live_invite_user_ids = 28;
  string live_type = 29;
  int64 live_duration = 30;
  int64 live_status = 31;
  string live_status_text = 32;
  int64 image_width = 33;
  int64 image_height = 34;
  string menu = 35;        // [1.6.46] 快捷菜单附加数据
  string llm_params = 36;  // [1.6.46] 大模型参数 JSON
  string tip = 37;         // 系统提示文本
}

// 发送消息新增 9:media_info
message MediaInfo {
  string file_name = 1;
  string etag = 2;
  string mime_type = 3;
  int64 type = 4;
  int64 height = 5;
  int64 width = 6;
  int64 size = 7;
  string storage_location = 8;
  string extension_str = 9;
}
```
