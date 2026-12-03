# 智巡云 Java 工具网关接入与验证说明

交付日期：2026-11-10。状态：Java 网关代码与自动化测试已完成，默认关闭，尚未连接 Python Agent 或进行真实业务数据库联调。

## 1. 已实现范围

在现有 `inspection-server` 内新增 `com.zhixunyun.ai` 包，不增加 Maven 模块，不增加依赖，不改数据库，也不复制既有业务 Service。网关是受限制的业务工具入口，不是 Spring Cloud Gateway 或任意 URL 转发器。

调用链：用户 JWT → Java 签发短期运行授权 → Python 持有服务密钥及运行授权 → Java 工具入口 → 原有 Service/Mapper。

新增能力：8 个只读工具、运行授权签发和撤销、Redis 原子额度、用户状态与 tokenVersion 复核、角色及资源权限、严格参数白名单、输出字段白名单、来源引用、调用摘要日志。没有开放派单、修改工单、删除数据等写操作。

原先未提交的 FileController、FileServiceImpl、application.yaml 改动予以保留，本次没有修改这些文件。

## 2. 启用方法

新增配置文件：`inspection-server/src/main/resources/application-ai-gateway.yaml`。需在原有运行配置中**追加** `ai-gateway` profile，保留原先已激活的 profile，并设置以下环境变量：

| 环境变量 | 值 |
|---|---|
| AI_GATEWAY_ENABLED | true |
| AI_GATEWAY_SERVICE_KEY | 独立生成的随机密钥，32～512 字符，建议至少 32 字节随机数编码 |

例如原本无 profile 时设置 `SPRING_PROFILES_ACTIVE=ai-gateway`；已有 `dev` 时使用 `dev,ai-gateway`。在 IDE 运行配置中设置即可。密钥必须由 Java 与 Python 服务端共享，不放进 Git、浏览器、模型提示词或日志，不复用 JWT 密钥。

未激活配置或未启用开关时，新增接口不会注册；启用但密钥缺失或长度不合格时，启动失败。禁用时既有业务无需 AI 服务即可继续使用。

网关复用原项目的 MySQL、Redis 连接配置。Redis 不可用时拒绝授权，不降级为放行。没有自动创建数据库表。部署时仅让 Python 服务访问 `/internal/ai-tools/**`，跨机器使用 TLS；路径名称本身不提供网络隔离。

## 3. 运行授权接口

### 创建

`POST /api/ai/tool-runs`

请求头：`Authorization: Bearer <当前用户JWT>`。无需请求体，不接受指定用户、角色或工具权限。

成功响应沿用项目 `Result`，`code=0`，`data` 包含：

- `runId`：本轮 UUID。
- `runGrant`：本轮 43 字符随机凭据，只在签发时返回原文。
- `expiresAt`：到期时间。
- `maxCalls`：默认 6 次。
- `maxListRecords`：默认 40 条列表预算。
- `allowedTools`：依据当前角色签发的工具名称列表。

授权默认 60 秒，不续期；三个预算配置只能调小，不能突破 60 秒、6 次、40 条上限。Redis 保存 grant 的 SHA-256 摘要，不保存原文。用户 ID 与 tokenVersion 使用字符串形式保存，避免 Redis Lua 的数字精度损失。

### 撤销

`DELETE /api/ai/tool-runs/{runId}`，同样携带当前用户 JWT。只能撤销本人仍存在的授权；已经不存在的授权幂等成功。删除授权后，后续调用以及返回前复核均拒绝通过。

当前签发接口供独立联调使用。未来 Java 对话入口可直接调用 `AiRunService.issue()`，将凭据交给 Python，不需要让浏览器再转发凭据。**本次授权绑定用户和 runId，尚未绑定 conversationId；会话所有权、同会话并发和取消传播属于后续对话入口的实现范围。**

## 4. 工具接口与参数

所有工具统一使用 `POST /internal/ai-tools/{toolName}`，`Content-Type: application/json`，请求体直接是工具参数对象，不再包一层 arguments。

三个必需请求头：

```text
X-AI-Service-Key: <服务端独立密钥>
X-AI-Run-Id: <本轮runId>
X-AI-Run-Grant: <本轮runGrant>
```

| 工具 | 允许角色 | 参数白名单 |
|---|---|---|
| list_work_orders | ADMIN、MAINTAINER | workOrderNo、equipmentId、status、priority、createdFrom、createdTo、pageNum、pageSize |
| get_work_order_detail | ADMIN、MAINTAINER | workOrderId，必填 |
| list_work_order_operations | ADMIN、MAINTAINER | workOrderId，必填 |
| list_fault_records | ADMIN、INSPECTOR、MAINTAINER | faultNo、equipmentId、faultLevel、status、reportedFrom、reportedTo、pageNum、pageSize |
| get_fault_record_detail | ADMIN、INSPECTOR、MAINTAINER | faultRecordId，必填 |
| list_inspection_tasks | ADMIN、INSPECTOR | taskNo、status、taskDateFrom、taskDateTo、pageNum、pageSize |
| get_inspection_task_detail | ADMIN、INSPECTOR | inspectionTaskId，必填 |
| get_dashboard_overview | ADMIN、INSPECTOR、MAINTAINER | 空对象 `{}` |

列表参数均可省略；默认 pageNum=1、pageSize=10，pageNum 最大 10000，pageSize 最大 20。ID 必须是正整数，禁止字符串 ID、浮点数和布尔值。日期使用 `YYYY-MM-DD`，开始和结束同时提供，含首尾不超过 31 天。枚举使用项目现有枚举名称；不能用数字代替枚举。

未知字段、null、重复 JSON 字段、拼接多个 JSON、超长参数或超过 8 KiB 的请求体均拒绝。不能传 userId、role、maintainerId、reporterId、inspectorId、SQL 或 URL。管理员在当前工具版本也不能通过人员 ID 任意筛选。

权限来源：网关显式限制角色；业务 Service 根据绑定的 BaseContext 校验资源归属。维修员只能读其负责工单，巡检员只能读其负责任务，故障与仪表盘沿用现有角色范围。读取后再次检查返回资源的访问权，再检查用户状态、角色、tokenVersion 和授权有效性。ThreadLocal 在成功和失败路径均清理。

## 5. 返回契约与预算

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "runId": "本轮UUID",
    "tool": "get_work_order_detail",
    "fetchedAt": "取数时间",
    "scope": "CURRENT_USER",
    "filters": {"workOrderId": 9},
    "result": {
      "data": {"id": 9, "workOrderNo": "示例编号"},
      "pagination": {},
      "sources": [{"sourceId": "workOrder:9", "businessType": "workOrder", "businessId": 9}],
      "truncated": false
    }
  }
}
```

上面是结构示例，不代表数据库存在此记录。管理员 scope 为 GLOBAL，其他角色为 CURRENT_USER；后者包含原业务中的本人负责、本人上报等具体关系，不代表每种查询使用同一列过滤。

列表 `result.data` 为数组，pagination 提供 pageNum/pageSize/total/hasMore。存在后续页时 truncated=true；Agent 不能把一页当作全部数据。仪表盘返回聚合字段，sources 为空，应依据 tool、scope 和 fetchedAt 说明统计口径。

每次获得授权后，调用额度立即原子扣减，业务查询失败也不返还。列表按请求 pageSize 预扣记录预算，不按实际返回数量返还。因此两次 pageSize=20 后不能继续取列表，但仍可在剩余调用额度内查询详情。详情和操作记录不扣列表预算，有独立输出限制：操作记录最多 50 条；任务详情最多 20 台设备，每台最多 20 个检查项目。上述条数是返回上限，原业务 Service 可能先加载更多数据。

工具响应的 data 部分序列化超过 64 KiB 时整体拒绝，不截断 JSON。字段白名单排除人员姓名、人员 ID、附件地址等；**业务描述、处理意见等自由文本仍可能包含人工填写的个人信息，不等于已完成文本敏感信息识别。**

| HTTP / code | 含义 | Python 处理建议 |
|---|---|---|
| 400 / 15001 | 参数不合法或未知工具 | 修正参数，不能任意替换接口地址 |
| 401 / 15002 | 服务凭据或运行授权无效、过期 | 停止本轮，由可信 Java 入口决定是否重开 |
| 403 / 15003 | 工具/用户权限不满足 | 明确告知无权访问，不绕过 |
| 429 / 15004 | 本轮调用或列表额度耗尽 | 停止查询，说明已有证据范围 |
| 503 / 15005 | Redis 授权服务不可用 | 返回暂不可用，不绕过授权 |
| 413 / 15006 | 请求或结果过大 | 缩小查询范围 |

原业务的权限拒绝、资源不存在等异常沿用原有 HTTP 状态与业务码。Python 同时检查 HTTP 状态和 Result.code，不能把错误消息当作业务证据。成功和网关错误设置 Cache-Control: no-store。

## 6. 一次最小联调

在本地启动已配置好数据库和 Redis 的 Java 应用后，使用登录得到的真实 JWT：

1. 调用 POST `/api/ai/tool-runs`，取出 runId 和 runGrant。
2. 在 60 秒内，带三个内部请求头调用 POST `/internal/ai-tools/get_dashboard_overview`，请求体 `{}`。该工具不需要预先知道业务 ID，适合首次验证链路。
3. 确认 code=0、scope 符合当前角色、fetchedAt 有值。
4. 删除任意一个内部凭据请求头重试，必须得到 401。
5. 调用 DELETE 撤销授权，再使用原凭据调用工具，必须得到 401。

下一步接 LangChain 时，工具函数只公开上表中的业务参数；服务密钥、runId 和 runGrant 由 Python 运行上下文注入，不出现在模型工具参数、提示词、checkpoint 或 tracing 中。固定 Java 服务地址与工具路径，设置网络超时，避免对已经消耗额度的请求盲目重试。

## 7. 已执行验证

使用 Java 17、项目现有 Maven 及缓存依赖离线编译，运行命令：

```text
mvn -o -pl inspection-server -am test "-Dtest=*Test,!InspectionServerApplicationTests" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" "-Dai.test.redis.port=<隔离测试Redis端口>"
```

结果：**130 项通过，0 失败、0 错误、0 跳过，其中新增网关测试 41 项。** Redis 测试使用独立本机进程、随机端口、关闭持久化，未连接项目配置的 Redis；验证并发 24 次最多允许 6 次、累计列表额度、TTL 不延长、过期、撤销、错误凭据、Redis 故障和超大整数身份精度。执行后关闭测试进程。

新增测试文件：AiGatewayConfigurationTest、AiGatewayHttpTest、AiRedisRunStoreTest、AiRunServiceTest、AiToolDispatcherTest。HTTP 测试基于 MockMvc，业务依赖使用 mock；已有业务权限测试同步通过。未运行需要完整业务基础设施的 InspectionServerApplicationTests，未启动完整业务应用，未执行真实业务库端到端联调。未提供测试 Redis 端口时，5 项 Redis 测试会跳过，不能将这种结果描述为已验证 Redis。

## 8. 代码定位与后续边界

新增主代码均在 `inspection-server/src/main/java/com/zhixunyun/ai/`：

| 文件 | 职责 |
|---|---|
| AiGatewayConfiguration / AiGatewayProperties | 默认关闭、配置约束、组件装配 |
| AiRunController / AiRunService | JWT 用户签发与撤销、服务身份、用户失效复核 |
| AiRun / AiRunStore / RedisAiRunStore | 授权数据、存储接口、Lua 原子额度与 TTL |
| AiTool | 固定 8 个工具与角色矩阵 |
| AiToolGatewayController | 内部认证、请求上限、身份上下文、响应上限、日志 |
| AiToolDispatcher | 参数与字段白名单、Service 映射、来源与资源复核 |
| AiGatewayException / AiGatewayAdvice | 网关错误及 HTTP 状态 |

本次完成的是 Java 工具网关，不代表完整 Agent 已交付。后续仍需 Java 对话入口与会话绑定、Python LangChain 工具适配、对话状态、最终答案权限复核、前端入口和真实隔离数据联调。当前仅实现单次运行配额，未实现按用户/日的签发限流；当前日志记录已授权调用的 runId、tool、成功与耗时，尚无持久化全链路审计或指标面板。

资源返回前复核能缩小权限变化窗口，但不构成跨多个 SQL 和并发业务修改的数据库快照保证。模型接入前需另行处理自由文本敏感信息及提示注入；业务文本始终应作为数据，不能改变工具权限。
