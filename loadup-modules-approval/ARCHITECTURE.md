# 通用审批模块设计

**通用模块已实现，Pay 示例为待接入设计。** 本文说明审批模块的数据、页面和接入协议。实际装配和接口入口见 [README](README.md)。

## 1. 模块职责与一期范围

审批模块回答三个问题：这笔申请审的是什么版本，接下来谁可以办理，最终由谁作了什么决定。接入方拥有业务数据，并决定批准结果如何生效。例如，Pay
负责冻结合约和完成签约，审批模块负责两级人员选择、流转和审批证据。

一期采用 PostgreSQL
持久化的顺序审批。一个模板可以有一至多个有序步骤，每步接受一名合格人员的决定。支持共享角色待办、提交时选人、运行中换人、驳回、撤回和历史查询。并行会签、条件网关、加签和任意节点回退属于后续需求，一期无需
BPM 引擎。

| 组成              | 职责                                                                                                  |
|-------------------|-------------------------------------------------------------------------------------------------------|
| `approval-client` | 提供 Java Facade、Command、Query、DTO 和结果事件契约。业务方可只依赖此层。                            |
| `approval-core`   | 管理模板版本、实例、步骤、权限、事务和可靠投递。身份适配器负责候选搜索、范围校验和稳定主体 ID 映射。  |
| `approval-web`    | 提供模板管理、发起、办理、调整和查询接口。从已验证身份取得接入应用、操作者和授权范围。                |
| LoadUp Admin      | 提供模板编辑器、可复用的申请选人面板、我的待办、实例详情与调整记录。接入方也可以用相同 API 自建页面。 |
| 接入应用          | 注册业务类型与接入身份，授权发起，保存冻结业务内容，提供受控详情，消费审批结果。                      |

模块按 `client / core / web` 交付。内部身份可接 UPMS，外部身份须映射到受信身份域。角色、部门、用户和默认审批人由管理员在线维护。Java
或部署配置仅负责业务标识、身份适配和结果接收方式等技术接入。模块分层遵循[业务模块架构](../ARCHITECTURE.md)。

`ApprovalService` 和 `ApprovalDefinitions` 负责用例、权限与事务。持久化操作由 `ApprovalStore` 提供，步骤推进、模板发布和操作流水的 SQL 集中在 Store。

## 2. 模板、实例与业务版本

| 对象     | 标识与生命周期                                                   | 使用规则                                                                                                     |
|----------|------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------|
| 流程模板 | `appCode + flowKey`，例如 `pay-productcenter / contract.publish` | 接入方登记稳定标识。模板管理员在页面或管理 API 中编辑草稿。                                                  |
| 模板版本 | `definitionId + version`，状态为 `DRAFT / ACTIVE / RETIRED`      | 同一流程最多一个草稿、一个启用版本。发布时校验规则，原子退役前版并启用新版。编辑已发布模板要从其复制新草稿。 |
| 业务引用 | `businessType + businessId + businessVersion + contentHash`      | 接入方保存该版本的冻结内容并计算摘要。相同业务版本始终对应相同内容。改动条款应产生新业务版本。               |
| 审批实例 | `instanceId`，引用一个已发布模板版本和一个业务引用               | 发起时展开所有步骤，保存各步规则和本次指派。模板升版后，旧实例仍按原规则办理；经授权的换人独立留痕。         |

发起页先取得当前模板版本及步骤，再带 `expectedDefinitionVersion`
提交。如果期间模板升版，服务端返回版本冲突，页面刷新后让经办人重新确认人员。网络超时后用原幂等键重试，应优先返回已经创建的实例。

## 3. 审批人在线编辑

### 3.1 模板编辑页

流程管理员可以新增、重排、删除草稿步骤。每一步填写稳定的步骤标识、名称、指派方式、候选范围及默认值。人员控件展示姓名、部门及可区分同名人员的信息，保存身份域内的稳定
ID。候选范围可由管理员从有权管理的角色、部门或用户集合中选择。多个限制取交集；同一限制中的多个备选值取并集。

| 指派方式                     | 模板页如何配置                                         | 本次实例如何办理                                           |
|------------------------------|--------------------------------------------------------|------------------------------------------------------------|
| 指定用户 `USER`              | 在线选择一名默认人员，可配置提交时允许改选及改选范围。 | 保存具体用户；只有该用户在仍符合资格时可办。               |
| 角色待办 `ROLE`              | 在线选择一个角色，可叠加部门等范围。                   | 符合范围的在岗成员共享一个待办，第一名成功办理后该步结束。 |
| 发起时选人 `SELECT_AT_START` | 设置候选范围，可设置默认人员。                         | 发起人必须为该步确认一名具体人员，缺选时提示步骤名称。     |

模板级策略包括允许撤回、禁止发起人自审和各步骤实际办理人必须不同。模板发布时检查步骤非空、步骤标识唯一、指派规则完整、引用主体可识别、默认人选在范围内。模板后台发布、退役和恢复为新版本均需记录操作者及时间。

### 3.2 申请页与运行中调整

| 页面             | 可操作人员                               | 编辑效果                                                                                                                         |
|------------------|------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| 业务申请页       | 有业务发起权限的经办人                   | 展示所有步骤和默认人选。允许改选的步骤可搜索、替换、清除后重选。提交前检查必选项、人员资格和人员冲突。                           |
| 审批详情页       | 拥有该应用、该流程和该对象调整权限的人员 | 在“调整审批人”中批量修改当前或未来步骤，填写原因。已完成步骤只读。当前步骤调整成功后，原待办立即失效；未来步骤到达时才通知新人。 |
| 我的待办及时间线 | 当前合格审批人、具备查看权限的业务参与人 | 列表按实时资格过滤。详情分别展示原指派、当前指派、实际办理人、审批意见和历次调整。业务明细由接入方针对冻结版本再次授权。         |

运行中调整只能在该步原候选范围内指定新人。共享角色待办也可收窄为范围内的一名人员，原角色约束继续有效。人员调整权限与审批决定权限分别授予；调整原因、操作者、前后人选和生效版本必须写入同一事务。候选搜索、权限控制和保存结果均由服务端校验，页面按钮仅反映可执行操作。

若禁止自审或要求两级不同人，提交和换人都按**调整后的整套指派**
校验。已完成步骤的实际办理人、未来已锁定的具名人选都要纳入判断。例如终审已指定李宁，李宁即使同时拥有初审角色，也不能领取本单初审。对于多个共享角色步骤，须能为剩余各步分配互不冲突的合格人员；当前决定也要为后续步骤留下可行人选。运行中资格变化导致无人可办时，详情显示受阻步骤，授权人员可在原范围内换人，或按策略撤回重提。人员变化不能自动放行。

## 4. 数据库设计

下表为 PostgreSQL 逻辑结构。主键 `id` 和业务引用沿用宿主 ID 约定，时间使用带时区时间戳，版本号为整数，快照、变更明细使用
`jsonb`。主体 ID 带身份域，授权范围由可信部署及接入应用确定。下文唯一键均在该部署范围内生效。跨应用引用为不透明标识；表间关联由应用校验、唯一约束和本地事务维护，不定义外键。

| 表                                  | 核心字段                                                                                                                                                                                                                     | 键、查询与不变量                                                                                                                                                                         |
|-------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `approval_definition` 模板版本      | `id, app_code, flow_key, version, name, status, spec_jsonb, spec_hash, revision, created_by, updated_by, published_by, published_at, retired_by, retired_at`                                                                 | 唯一 `(app_code, flow_key, version)`；分别对 `DRAFT`、`ACTIVE` 建部分唯一索引。草稿用 `revision` 防止覆盖。发布后的步骤和策略不可改写。                                                  |
| `approval_instance` 申请            | `id, definition_id, app_code, flow_key, business_type, business_id, business_version, content_hash, title, applicant_id, start_key, request_hash, status, revision, created_at, finished_at, delivery_task_id, delivered_at` | 通过 `(app_code, flow_key, definition_id)` 关联所属流程的模板版本，由应用校验。唯一 `(app_code, start_key)`。对 `PENDING` 建部分唯一索引 `(app_code, flow_key, business_type, business_id, business_version)`。支持按业务引用查询历次申请。 |
| `approval_instance_step` 步骤及待办 | `id, instance_id, step_key, step_order, step_name, rule_snapshot, assignee_user_id, assignee_role_id, status, activated_at, completed_at, completed_by`                                                                      | 唯一 `(instance_id, step_key)`、`(instance_id, step_order)`，每个实例最多一条 `PENDING`。用户与角色指派列恰填其一。分别在待办状态上索引用户及角色；查询时继续检查范围和人员隔离策略。    |
| `approval_action` 操作流水          | `id, instance_id, step_id, action, actor_id, matched_principal, reason, changes_jsonb, command_key, command_hash, result_revision, result_jsonb, occurred_at`                                                                | 只追加。唯一 `(instance_id, command_key)` 和 `(instance_id, result_revision)`。实例级事件可不填 `step_id`；步骤级事件校验步骤归属。按实例、版本顺序查询。                                |

`rule_snapshot` 保存模板指派方式、候选范围及提交时可编辑性。用 `assignee_user_id` 与 `assignee_role_id` 表示当前指派。
`SUBMITTED` 流水保存初始整套指派，`ASSIGNEE_CHANGED` 在一条流水内保存本次批量调整的每步旧值、新值和原因；
`APPROVED_STEP / REJECTED_STEP` 保存办理时命中的实际身份或角色。角色后来更名或人员调岗仍可追溯。申请标题和流水只保存审批所需摘要，合同正文及商户资料由
Pay 保存。

实例及其所有步骤在发起事务内建立。第一个步骤为 `PENDING`，后续为 `WAITING`。通过后将当前步设为 `APPROVED`
并激活下一步；最后一步通过使实例成为 `APPROVED`。驳回使当前步成为 `REJECTED`、未来步骤成为 `CANCELLED`，实例成为 `REJECTED`
。撤回使当前及未来步骤成为 `CANCELLED`、实例成为 `WITHDRAWN`。终态实例没有待办，历史决定仍可查。

## 5. 写入、幂等与结果投递

1. **发起。** 以接入应用和 `startKey`
   去重，对主体、流程、预期版本、业务引用和人选计算请求摘要。同键同内容且身份有权则返回原实例；同键不同内容返回冲突。不同键对同一业务版本并发提交由活动实例唯一约束裁决。驳回或撤回后重新送审使用新键，新实例可追溯到同一业务引用。
2. **办理、换人、撤回。** 锁定实例，在可信身份下检查命令是否已成功执行。相同操作者以相同键和内容重试，返回流水中记录的原结果；新命令必须匹配
   `revision`。在同一短事务内复核步骤、指派和权限，更新步骤与实例、递增版本、追加流水。换人和办理并发时，后到的一方刷新详情。审批人与接入服务身份均不得代填他人的决定。
   默认 UPMS 适配器按角色分页读取共享待办候选人，再按用户、部门和账号状态校验。
   可行性检查按步骤保留足以判断不同办理人约束的候选数，避免持流程锁期间扫描全部用户。
3. **投递。** 终态事务同时登记框架可靠任务，提交后再调用消费者。事件使用稳定 `eventId` 并携带
   `schemaVersion, instanceId, appCode, flowKey, definitionVersion, business, outcome, finishedAt`
   。结果接收通道在接入登记时绑定，远程通知须验证服务身份；每次重试使用相同事件标识。复用[框架可靠任务](../../loadup-framework/loadup-components/reliability/loadup-components-task/README.md)。
4. **恢复。**
   消费方将事件去重记录与本地业务结果或待执行意图在同一事务内持久化，再确认接收。远端超时可重投；重试耗尽后显示投递状态，具备权限的人员可重放原事件。接入方也可主动查询实例并按同一业务幂等条件补偿。通知提醒失败不影响工作台待办。

```mermaid
sequenceDiagram
    participant B as 业务应用
    participant A as Approval
    participant T as 可靠任务
    B->>A: startKey、业务版本、审批人
    A-->>B: 实例 ID
    A->>A: 核验办理人和 revision，推进步骤
    opt 到达终态
        A->>T: 同事务登记结果事件
        T->>B: 提交后按 eventId 投递
        alt 消费成功或已处理
            B-->>T: 确认
        else 暂时失败
            T->>T: 重试，耗尽后允许人工重放
        end
    end
```

实例终态和结果送达是两个独立状态。接入方查询补偿和消费推送时应共用业务幂等判断。

## 6. Java 和 HTTP 接入契约

宿主为接入应用分配 `appCode`、应用权限和身份目录，再按需登记结果接收方。管理员在线建立并发布流程。Java 嵌入方式由宿主装配
core，远程调用方式由审批服务持有审批库。每个流程选定一个权威运行位置，两种入口共用同一套审批规则。

### 6.1 Java

以下为 Facade 调用示意。人员来自页面本次选择；`caller` 由认证适配层构造。Pay 的发起人取业务经办人，服务间重试保留受信的原始提交身份。

```java
var command = new Approval.Start(
    "contract.publish", form.definitionVersion(),
    new Approval.Business("merchant-contract-proposal", proposal.id(),
                          proposal.version(), proposal.snapshotHash()),
    form.title(), form.selectedApprovers());

Approval.Instance started = approvalFacade.start(
    caller, "pay-productcenter", proposal.startKey(), command);
Approval.Detail detail = approvalFacade.detail(
    caller, "pay-productcenter", started.id());
```

| 用例                 | Java 契约示意                                               | 结果                                                                         |
|----------------------|-------------------------------------------------------------|------------------------------------------------------------------------------|
| 管理模板             | `approvalFacade.createDraft / saveDraft / publish / retire` | 返回草稿修订号或已发布模板版本。                                             |
| 选择候选人           | `approvalFacade.candidates / instanceCandidates`            | 按模板版本或实例步骤，分页返回当前调用者可选人员。                           |
| 运行中换人           | `approvalFacade.changeAssignees`                            | 命令带步骤与新人列表、原因、预期实例版本、幂等键。返回新版本。               |
| 我的待办、决定、撤回 | `approvalFacade.myTasks / decide / withdraw`                | 决定绑定具体步骤 ID；写操作返回决定后的实例状态和版本。                      |
| 消费结果             | `ApprovalOutcomeHandler.handle(event)`                      | 根据业务引用和事件标识执行本地处理；运行位置不同的消费者可使用下述通知契约。 |

### 6.2 HTTP

基路径为 `/api/v1/approval/{app}`，业务接入服务只能操作其登记范围，人工管理、换人和办理要求可验证的个人身份。对象详情对发起人、当前有权办理的人员、获授权历史参与者和归属应用按范围开放。申请正文、任意用户
ID 或自报的 `appCode` 均不能授予调用权限。

| 方法与相对路径                                                                                         | 主要输入与行为                                                                                                                       |
|--------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------|
| `GET /definitions`、`POST /definitions/drafts`、`GET /definitions/{id}`、`PUT /definitions/{id}/draft` | 新建或从已有版本复制草稿、读取及保存步骤、人选、范围和策略。保存携带草稿版本。模板编辑器通过有权访问的身份目录搜索用户、角色和部门。 |
| `POST /definitions/{id}/publish`、`POST /definitions/{id}/retire`                                      | 流程管理员带预期版本提交。退役后停止按该版发起，已发起实例可继续。                                                                   |
| `GET /flows/{flowKey}/active`、`GET /flows/{flowKey}/steps/{stepKey}/eligible-users`                   | 申请页读取启用版和各步约束；携带模板版本、搜索词和分页条件查候选人。                                                                 |
| `POST /instances`                                                                                      | 提交业务引用及各步骤选人。首次成功返回实例 ID、定义版本、当前步骤、状态、实例版本。                                                  |
| `GET /instances`、`GET /instances/{id}`、`GET /tasks/mine`                                             | 查看步骤、指派和流水，或分页查询当前个人待办。实例详情返回版本供后续编辑。                                                           |
| `GET /instances/{id}/steps/{stepKey}/eligible-users`、`PATCH /instances/{id}/assignments`              | 查询该实例可选新人，再批量保存调整。后端按整批最终结果校验，全部成功才生效。                                                         |
| `POST /tasks/{stepId}/decisions`、`POST /instances/{id}/withdraw`                                      | 决定为 `APPROVE / REJECT`，驳回必填意见。发起人可在模板允许时撤回待审申请。                                                          |

发起、换人、决定和撤回携带 `Idempotency-Key`。创建后修改实例时另带 `If-Match`，值取实例版本。模板编辑的 `If-Match`
取模板修订号。相同请求重放返回原结果。身份缺失返回 401，权限不足返回 403，对调用者不可见的对象返回 404。幂等键内容不一致、模板已换版、步骤已办返回
409，修订号过期返回 412，人选或业务参数无效返回 422 并指出步骤。

**发起示例。** 经办人在申请页选定王敏（`u205`）、陈涛（`u309`）。下面的 `H1` 代表完整的合约快照摘要。调用 `POST /instances`，幂等键取
`submit-CP1042-v1-a1`。

```json
{
  "flowKey": "contract.publish",
  "expectedDefinitionVersion": 1,
  "business": {
    "type": "merchant-contract-proposal",
    "id": "CP-1042",
    "version": "1",
    "contentHash": "H1"
  },
  "title": "商户 M1008 合约发布",
  "selectedApprovers": { "business-review": "u205", "risk-review": "u309" }
}
```

返回 `id=A-9001, definitionVersion=1, status=PENDING, revision=1`。当前步骤可从实例详情中读取。初审通过后版本变为
2。如需更换终审人，调用 `PATCH /instances/A-9001/assignments`，携带 `If-Match: "2"` 和独立幂等键。成功返回版本 3。

```json
{
  "changes": [{ "stepKey": "risk-review", "assigneeId": "u412" }],
  "reason": "陈涛休假，李宁接办本次终审"
}
```

## 7. Pay 商户合约两级审批

本例将“合约发布”落实为商户合约正式签约。当前 ProductCenter 发布目录，MerchantCenter 负责商户签约和初始额度发布。以下为审批接入示例，尚未接入签约运行流程。签约预览与正式签约各自读取资料和组装快照，快照摘要包含合约
ID。Pay 应在送审时确定正式合约
ID，并冻结实际送审的条款、事实来源和时间字段，否则再次组装可能得到另一份合约。[签约用例](../../loadup-pay/loadup-pay-merchantcenter/loadup-pay-merchantcenter-service/src/main/java/io/github/loadup/merchantcenter/contract/app/service/MerchantContractService.java) · [快照摘要](../../loadup-pay/loadup-pay-merchantcenter/loadup-pay-merchantcenter-service/src/main/java/io/github/loadup/merchantcenter/contract/domain/model/SnapshotDigest.java) · [ProductCenter 架构](../../loadup-pay/loadup-pay-productcenter/ARCHITECTURE.md)

**Pay 持久化。** 建议在 productcenter 保存 `contract_publish_proposal`，包括
`proposal_id, proposal_version, contract_id, plan_version_id, snapshot_payload, snapshot_hash, applicant_id, start_key, approval_instance_id, state, last_failure`
。每个提案版本不可变；同版本驳回后允许再次送审时，另存以 `start_key` 标识的送审尝试和实例关联，保留全部历史。Pay
锁定提案后记录当前有效尝试，作废的尝试不能触发生效。正式合约 ID 及其首个 revision 受本地唯一约束。

| 顺序          | 操作与可见结果                                                                                                           | 一致性要求                                                                                                                |
|---------------|--------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------|
| 1. 发布模板   | Pay 管理员在模板页添加“业务初审”“风控终审”，分别选择业务、风控候选范围，两步都选“发起时选人”。启用禁止自审、两级不同人。 | 发布 `contract.publish v1`。人员调整由页面及管理 API 完成。                                                               |
| 2. 冻结并送审 | 经办人提交商户 M1008 的 `CP-1042 v1`，选择王敏初审、陈涛终审。Pay 预分配合约 ID，保存冻结快照及摘要 H1。                 | 同事务保存提案和待发起意图；提交后以稳定键发起审批并绑定 A-9001。超时重试取得原实例。待签提案不能用于交易准入。           |
| 3. 初审       | 王敏查看 H1 的冻结详情并通过，页面显示王敏的实际决定，陈涛收到终审待办。                                                 | 初审关闭与终审激活在同一审批事务内。                                                                                      |
| 4. 调整终审   | 陈涛休假。授权管理员在 A-9001 详情中选李宁（`u412`）、填写原因并保存。                                                   | 陈涛的旧页面再次办理会被拒绝。王敏已办初审，因此不在终审可选名单。此操作不修改模板或 H1。                                 |
| 5. 终审       | 李宁查看同一份 H1 并通过。审批端显示 `APPROVED`，Pay 可显示“审批通过，待签约”。                                          | 同事务登记审批终态及可靠结果任务。                                                                                        |
| 6. 正式签约   | Pay 核对事件来源、实例、当前送审尝试、提案版本、H1 及现时签约资格，按已冻结内容写入正式合约和不可变 revision 1。         | 在 Pay 本地事务写入合约、更新提案状态并完成业务去重。重复通知或人工恢复均取得同一合约。所有正式签约入口共用这项批准检查。 |

若初审后修改费率，需结束旧申请，创建 `CP-1042 v2` 及新摘要重新送审。若终审后数据库暂时不可用，按同一实例及提案恢复签约。若销售方案已停售或商户已失去资格，Pay
记录生效失败原因，冻结内容和已作出的审批决定继续保留。Pay 收到通知时若发起响应尚未完成本地绑定，应先持久化待处理事件，待绑定核实后再签约。

## 8. 验收场景

| 场景             | 可观察结果                                                                                                                             |
|------------------|----------------------------------------------------------------------------------------------------------------------------------------|
| 在线配置与复用   | 管理员仅通过页面新建两级模板、搜索用户并改选角色。另一业务应用可通过 Java 或 HTTP 发起自己的流程，两方模板、候选和业务数据按授权隔离。 |
| 模板升版         | V1 申请仍按 V1 办理，V2 的默认人选只对新申请生效。停留在旧发起页的经办人会收到刷新提示。                                               |
| 页面与 API 一致  | 页面不可选择的越权用户、发起人或已办初审人，直接通过 API 或 Java 提交也被拒绝。普通发起人无法借换人接口获得调整权限。                  |
| 当前及未来换人   | 授权人能调整待审和等待步骤，能一次提交两步互换。原因和前后指派可追溯；完成步骤只读，旧办理人无权继续。                                 |
| 并发、重复、撤回 | 两人同时处理共享待办仅一项决定生效。换人、撤回和审批竞争只推进一次。原命令超时重试返回原结果；同键改内容返回冲突。                     |
| 人员变动         | 角色成员调离后不能办理。全部候选人失去资格时显示受阻步骤，调整或撤回后可恢复。                                                         |
| Pay 签约证明     | 从正式合约能查到唯一生效的提案版本、H1、审批模板版本、两位实际办理人和换人原因。旧版本通知、驳回通知、重复通知均不能产生额外正式合约。 |
| 投递故障         | 结果接收方短暂离线后可重投同一事件；业务也可按实例查询补偿。页面可区分审批完成、待签约、签约失败和已签约。                             |

## Web 适配

Web 层负责 HTTP 映射、身份提取和协议响应，不承载审批状态规则。

#### 请求路径

`ApprovalWebAutoConfiguration` 仅在 Servlet Web 环境且 `ApprovalFacade` 可用时注册 `ApprovalController`。控制器基路径为 `/v1/approval/{app}`，通过 JWT 校验主体及 `principal_type`，再把 subject、操作者类型和 authorities 转成 `Approval.Caller`。控制器将定义管理、候选查询、实例与待办操作委托给 `ApprovalFacade`。

代表性路由包括：`GET /definitions/{id}`、`POST /definitions/{id}/publish`、`POST /instances`、`PATCH /instances/{id}/assignments`、`POST /tasks/{stepId}/decisions` 和 `POST /instances/{id}/withdraw`。版本写操作读取 `If-Match`，命令重试使用 `Idempotency-Key`。

#### 边界

Web 依赖 core 和 client，并要求宿主提供资源服务器安全配置。授权范围与业务校验由 Facade 实现；外部路由前缀和认证规则由宿主决定。共享流程、权限与数据模型见[审批架构设计](ARCHITECTURE.md)。
