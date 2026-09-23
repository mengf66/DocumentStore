# DocumentStore 权限系统技术方案

## 1. 文档信息

- 状态：待评审
- 日期：2026-08-17
- 适用项目：DocumentStore
- 技术基线：Java 8、Spring Boot 2.6.13、MyBatis-Plus 3.4.0、MySQL、Redis、JWT
- 目标版本：权限系统第一版

## 2. 背景与目标

DocumentStore 面向社团内部协作，产品形态接近轻量级飞书文档库。成员既可以维护个人文档，也可以在社团和部门空间内协作；系统还需要支持指导老师、部门负责人和注册后的外部协作者。

权限系统需要同时解决以下问题：

1. 社团管理员、指导老师和部门负责人具有稳定但范围不同的治理职责。
2. 普通成员可以把某篇文档或某个文件夹单独分享给指定成员。
3. 部门可以批量获得文件夹权限，子资源默认继承父级权限。
4. 私密资源可以截断继承，仅允许直接授权的主体访问。
5. 外部协作者必须注册并登录，且只能访问受邀资源。
6. 权限变更需要及时生效、可解释、可撤销、可审计。

本方案只设计身份、组织、资源授权、分享和审计边界，不设计在线协同编辑协议、全文搜索、对象存储和文档版本差异算法。

## 3. 已验证现状

当前代码库只有基础登录认证，还没有资源授权能力：

- `JwtInterceptor` 只校验 JWT，并把学号写入请求属性。
- `JwtUtil` 使用学号作为 JWT subject，没有会话版本或主动撤销机制。
- `SecurityConfig` 只提供 `PasswordEncoder`，没有完整的 Spring Security 认证链。
- `UserServiceImpl` 仍直接比较明文密码，已声明的密码编码器没有参与校验。
- `User` 模型没有账号状态、社团成员关系和部门关系。
- 项目中尚无空间、文件夹、文档、分享、授权关系和审计模型。
- 数据库、Redis 和 JWT 凭据目前直接出现在配置文件中，正式部署前必须外置并轮换。

因此，权限功能不能只是在现有拦截器中增加角色判断。必须先建立稳定身份，再增加独立授权层。

## 4. 方案比较与结论

### 4.1 方案 A：只使用 RBAC

把管理员、指导老师、部门负责人、编辑者和查看者都建成角色。

优点是概念简单；缺点是无法自然表达“张三只把文档 A 分享给李四”。如果为每次分享创建角色，会产生大量与具体资源绑定的临时角色，形成角色爆炸。因此不采用。

### 4.2 方案 B：内置授权服务，组合 RBAC、ReBAC/ACL 和少量 ABAC

- 作用域 RBAC 管理社团和部门治理职责。
- ReBAC/ACL 管理用户、部门与具体资源之间的关系。
- ABAC 只处理账号状态、授权有效期、资源状态等强制条件。
- 统一 `AuthorizationService` 负责决策、解释和审计。

该方案与当前单体 Spring Boot + MySQL 架构匹配，权限来源容易解释，部署成本最低。第一版采用该方案。

### 4.3 方案 C：引入 Casbin、OpenFGA 或 SpiceDB

Casbin 擅长 ACL、RBAC 和部分 ABAC，但目录继承、个人空间与团队空间语义仍需业务侧建模。OpenFGA 和 SpiceDB 擅长 Zanzibar 风格的关系计算，但会增加独立服务、数据同步、可用性和运维成本。

当系统拆成多个服务、关系数量显著增长或多套系统需要共享授权结果时，再评估外部引擎。当前阶段不引入。

## 5. 核心原则与不变量

1. 默认拒绝：没有明确授权路径就拒绝访问。
2. 认证与授权分离：JWT 只证明身份，不承载完整角色和资源权限。
3. 治理角色与资源关系分离：角色描述稳定职责，关系描述动态分享。
4. 所有角色带作用域：技术部负责人不能自动管理其他部门。
5. 创建者与归属分离：团队空间文档归团队，创建者离开后文档仍保留。
6. 第一版不支持显式 `DENY`：私密资源使用 `RESTRICTED` 截断继承，避免允许、拒绝和继承发生复杂冲突。
7. 权限修改写库即为事实来源：缓存只加速读取，不能成为唯一权限状态。
8. 授权、撤权、分享、下载、删除和越权拒绝均可审计。
9. 外部分享不支持匿名长期访问：链接用于认领邀请，最终权限绑定注册账号。
10. 管理员和指导老师可以治理团队资源，但不能默认读取成员个人空间中的私密内容。

## 6. 总体架构

```mermaid
flowchart LR
    Client[客户端] --> Security[Spring Security JWT 认证]
    Security --> API[Controller / Application Service]
    API --> Authz[AuthorizationService]
    Authz --> Identity[用户与账号状态]
    Authz --> Org[社团、部门、角色]
    Authz --> Resource[空间与资源树]
    Authz --> Relation[资源关系]
    Authz --> Cache[Redis 权限缓存]
    Authz --> Audit[审计日志]
    API --> Domain[文档业务服务]
```

建议按职责增加以下包：

```text
com.feng.documentstore
├── security        JWT 过滤器、SecurityContext、401/403 处理
├── identity        用户身份、账号状态、登录会话
├── organization    社团、部门、成员和作用域角色
├── resource        空间、文件夹、文档元数据和资源树
├── authorization   权限动作、关系、决策和解释
├── sharing         邀请链接、认领、撤销和到期
└── audit           安全审计事件
```

`Controller` 不自行拼接权限规则，只调用应用服务；应用服务在读取或修改资源前调用 `AuthorizationService`。

## 7. 主体、资源、动作与关系

### 7.1 主体

第一版支持三种授权主体：

- `USER`：单个注册用户。
- `DEPARTMENT`：部门中的有效成员集合。
- `ORGANIZATION`：社团中的有效成员集合。

外部协作者是账号类别，不是组织角色。外部协作者默认不属于 `ORGANIZATION` 主体，只能通过直接资源关系获得权限。

### 7.2 资源

所有可授权对象统一为资源节点：

- `SPACE_ROOT`：个人、部门或社团空间根节点。
- `FOLDER`：文件夹。
- `DOCUMENT`：在线文档元数据。
- `FILE`：上传文件元数据。

资源形成单棵空间内的父子树。实际正文和二进制内容由其他模块保存，授权只引用资源 ID。

### 7.3 动作

第一版定义以下动作：

| 动作 | 含义 |
| --- | --- |
| `READ` | 查看资源元数据和内容 |
| `COMMENT` | 发表评论 |
| `EDIT` | 修改文档内容或文件元数据 |
| `CREATE_CHILD` | 在文件夹或空间中创建子资源 |
| `DOWNLOAD` | 下载文件或导出内容 |
| `MOVE` | 移动资源 |
| `SHARE` | 新增或撤销普通授权 |
| `MANAGE_PERMISSION` | 管理所有资源关系和继承模式 |
| `DELETE` | 移入回收站 |
| `RESTORE` | 从回收站恢复 |
| `PURGE` | 永久删除 |

### 7.4 资源关系

| 关系 | 默认包含的动作 |
| --- | --- |
| `OWNER` | 除平台级治理外的全部资源动作 |
| `MANAGER` | `READ`、`COMMENT`、`EDIT`、`CREATE_CHILD`、`DOWNLOAD`、`MOVE`、`SHARE`、`MANAGE_PERMISSION`、`DELETE`、`RESTORE` |
| `EDITOR` | `READ`、`COMMENT`、`EDIT`、`CREATE_CHILD`、`DOWNLOAD` |
| `COMMENTER` | `READ`、`COMMENT` |
| `VIEWER` | `READ`、`DOWNLOAD` |

`PURGE` 不授予普通 `MANAGER`，仅资源所有者和具备相应治理权限的角色可执行。后续如果需要“可查看但不可下载”，应增加资源级下载策略，不拆出大量新关系。

## 8. 作用域 RBAC

### 8.1 社团级角色

| 角色 | 能力边界 |
| --- | --- |
| `SUPER_ADMIN` | 管理社团配置、管理员、全部团队空间和审计；不能默认读取个人私密内容 |
| `CLUB_ADMIN` | 管理成员、部门和团队空间；不能解散社团、任免超级管理员或删除审计 |
| `ADVISOR` | 指导老师，管理成员和全部团队空间；不能解散社团、任免超级管理员或删除审计 |

普通成员不需要单独的社团角色记录。有效的 `organization_member` 关系即表示普通成员身份。

### 8.2 部门级角色

| 角色 | 能力边界 |
| --- | --- |
| `DEPARTMENT_LEADER` | 管理本部门成员、本部门空间和本部门授权 |

普通部门成员由有效的 `department_member` 关系表示，不需要额外角色。

### 8.3 角色作用域

角色分配必须包含：

```text
user_id + role_code + scope_type + scope_id
```

例如：

```text
张三 + DEPARTMENT_LEADER + DEPARTMENT + 技术部ID
```

指导老师和社团管理员的治理权限只覆盖社团、部门及其团队空间。个人空间中标记为私密的资源仍需直接授权；第一版不提供管理员绕过个人隐私的“紧急查看”接口。

永久删除属于高风险动作：个人资源所有者可以永久删除自己的回收站资源；团队资源只有 `SUPER_ADMIN` 和 `CLUB_ADMIN` 可以永久删除。`ADVISOR` 和 `DEPARTMENT_LEADER` 可以移入回收站及恢复，但不能永久删除。团队资源永久删除前至少保留 30 天回收期并写入审计。

## 9. 权限继承与冲突规则

每个资源节点具有一种继承模式：

- `INHERIT`：检查当前资源直接关系后，继续检查父资源关系。
- `RESTRICTED`：检查当前资源直接关系后停止向父级查找。

授权关系只增加能力，不使用显式拒绝。多个授权路径命中时取权限并集。

示例：

```text
技术部 --EDITOR--> 技术部文件夹
文档A --INHERIT--> 技术部文件夹
张三 --member_of--> 技术部
```

张三可以编辑文档 A。如果文档 A 改为 `RESTRICTED`，技术部关系不再向下生效，必须给张三或其他主体增加直接关系。

治理角色按空间归属生效，不受资源继承模式影响：部门负责人仍能治理本部门空间，社团管理员和指导老师仍能治理社团及部门空间；它们不能通过治理角色进入个人私密空间。

资源移动必须重新校验：

1. 操作者对源资源具有 `MOVE`。
2. 操作者对目标文件夹具有 `CREATE_CHILD`。
3. 移动不得跨社团。
4. 资源移动后立即按新父节点重新计算继承权限。
5. 将 `INHERIT` 资源移入权限更宽的目录时，接口必须返回权限扩大提示，客户端二次确认后执行。

## 10. 数据模型

### 10.1 身份与组织

```text
user
- id bigint PK
- student_number varchar UNIQUE NULLABLE
- email varchar UNIQUE NULLABLE
- password_hash varchar
- name varchar
- account_type INTERNAL / EXTERNAL
- status ACTIVE / LOCKED / DISABLED
- token_version int
- created_at / updated_at

organization
- id bigint PK
- name varchar
- status ACTIVE / ARCHIVED
- permission_version bigint
- created_at / updated_at

organization_member
- id bigint PK
- organization_id bigint
- user_id bigint
- status ACTIVE / SUSPENDED / LEFT
- joined_at / left_at
- UNIQUE(organization_id, user_id)

department
- id bigint PK
- organization_id bigint
- parent_id bigint NULLABLE
- name varchar
- status ACTIVE / ARCHIVED

department_member
- id bigint PK
- department_id bigint
- user_id bigint
- status ACTIVE / LEFT
- joined_at / left_at
- UNIQUE(department_id, user_id)

role_assignment
- id bigint PK
- user_id bigint
- role_code varchar
- scope_type ORGANIZATION / DEPARTMENT
- scope_id bigint
- granted_by bigint
- created_at
- UNIQUE(user_id, role_code, scope_type, scope_id)
```

应用层必须验证 `scope_type` 与 `role_code` 的合法组合，避免把部门角色授予社团作用域。

第一版不支持“加入上级部门就自动加入所有下级部门”或相反的隐式成员继承。一个用户属于哪个部门，由 `department_member` 明确记录；`department.parent_id` 只表达组织结构。

### 10.2 空间与资源

```text
space
- id bigint PK
- organization_id bigint
- type PERSONAL / DEPARTMENT / CLUB
- owner_user_id bigint NULLABLE
- department_id bigint NULLABLE
- root_resource_id bigint
- status ACTIVE / ARCHIVED
- created_at / updated_at

resource_node
- id bigint PK
- organization_id bigint
- space_id bigint
- parent_id bigint NULLABLE
- type SPACE_ROOT / FOLDER / DOCUMENT / FILE
- name varchar
- created_by bigint
- inheritance_mode INHERIT / RESTRICTED
- status ACTIVE / TRASHED / PURGED
- version bigint
- created_at / updated_at / deleted_at

resource_closure
- ancestor_id bigint
- descendant_id bigint
- depth int
- PRIMARY KEY(ancestor_id, descendant_id)
- INDEX(descendant_id, depth)
```

约束：

- 个人空间必须设置 `owner_user_id`，部门空间必须设置 `department_id`。
- 父子资源必须属于相同社团和空间。
- `SPACE_ROOT` 没有父节点，其他资源必须有父节点。
- `version` 用于乐观锁和缓存失效，不表示文档内容版本。
- `resource_closure` 保存资源祖先路径，当前节点到自身的 `depth` 为 0。它避免依赖特定 MySQL 版本的递归 CTE，并支持一次查询得到授权所需的祖先集合。
- 资源树最大深度为 32；创建和移动操作必须在事务中同步维护闭包表。

空间初始化和资源创建规则：

- 个人空间根节点给空间所有者写入 `OWNER`，子资源默认继承。
- 部门空间根节点给对应 `DEPARTMENT` 写入 `EDITOR`，部门负责人通过治理角色管理权限。
- 社团空间根节点给对应 `ORGANIZATION` 写入 `VIEWER`；需要全员投稿时，只对指定投稿文件夹授予 `EDITOR`。
- 成员在团队空间创建资源时记录 `created_by`，并获得该资源的直接 `MANAGER`；资源仍归团队空间，成员离开后不会被删除。
- 成员离开社团时，其团队资源 `MANAGER` 关系由管理员撤销或转移；个人空间按离社流程归档，不自动并入团队空间。

成员离社规则固定为：组织和部门主体权限立即失效；团队资源上的个人关系默认撤销，管理员可以在离社前把必要关系转换为限时外部协作；个人空间进入 30 天只读导出期，之后归档。管理员只能管理归档状态，不能读取个人私密内容。

### 10.3 资源关系

```text
resource_relation
- id bigint PK
- organization_id bigint
- resource_id bigint
- subject_type USER / DEPARTMENT / ORGANIZATION
- subject_id bigint
- relation OWNER / MANAGER / EDITOR / COMMENTER / VIEWER
- expires_at datetime NULLABLE
- granted_by bigint
- grant_source DIRECT / INVITATION / SPACE_INITIALIZATION
- status ACTIVE / REVOKED
- created_at / revoked_at
- UNIQUE(resource_id, subject_type, subject_id)
```

同一主体对同一资源只保留一个当前关系，关系等级变化、撤销和重新授权均更新该行；历史变化写入 `audit_event`。这样可以避免多条关系叠加和撤销记录导致唯一键冲突。

建议索引：

```text
INDEX(resource_id, status, expires_at)
INDEX(subject_type, subject_id, status)
INDEX(organization_id, resource_id)
```

多态主体无法完全依靠单个数据库外键保证完整性，写入必须经过授权服务校验主体存在且属于同一社团。

### 10.4 分享邀请与审计

```text
share_invitation
- id bigint PK
- token_hash varchar UNIQUE
- organization_id bigint
- resource_id bigint
- relation varchar
- inviter_id bigint
- target_email varchar NULLABLE
- expires_at datetime
- max_claims int
- claimed_count int
- status ACTIVE / EXPIRED / REVOKED / EXHAUSTED
- created_at

audit_event
- id bigint PK
- organization_id bigint
- actor_user_id bigint
- action varchar
- resource_id bigint NULLABLE
- target_type varchar NULLABLE
- target_id bigint NULLABLE
- result ALLOW / DENY / SUCCESS / FAILURE
- reason_code varchar
- request_id varchar
- ip varchar
- detail_json json
- created_at
```

邀请表只保存令牌哈希，不保存可直接使用的原始令牌。

## 11. 授权决策流程

统一接口：

```text
AuthorizationDecision check(
    userId,
    action,
    resourceId,
    requestContext
)
```

返回值至少包含：

```text
allowed
reasonCode
matchedSource
matchedRelationOrRole
```

决策顺序：

1. 校验用户、账号状态和登录会话。
2. 加载资源、空间及社团信息；资源不存在或已永久删除时拒绝。
3. 判断用户是有效社团成员还是外部账号。外部账号可以继续进入决策流程，但不会命中部门和社团主体关系，只能依靠自己的有效 `USER` 关系。
4. 应用强制条件：账号锁定、授权过期、邀请撤销、资源冻结等条件直接拒绝。
5. 检查空间范围内的治理角色。
6. 检查用户的直接资源关系。
7. 检查用户所属部门的资源关系。
8. 检查社团主体的资源关系。
9. 当前资源为 `INHERIT` 时，通过 `resource_closure` 按距离从近到远检查父级；父节点的直接关系可以命中，但遇到第一个 `RESTRICTED` 父节点后不再检查更高祖先。当前资源为 `RESTRICTED` 时只检查当前节点。
10. 把命中的角色或关系映射为动作；命中则允许，否则默认拒绝。
11. 对敏感允许结果和所有拒绝结果写入审计事件。

为避免越权，查询资源列表时不能先查出全部数据再逐条过滤。Mapper 查询必须以授权候选集、所属空间或可访问父节点作为约束；详情接口仍需再次执行单资源授权检查。

`CREATE_CHILD` 只对 `SPACE_ROOT` 和 `FOLDER` 生效。即使关系映射包含该动作，对 `DOCUMENT` 和 `FILE` 执行时也必须由资源类型校验拒绝。

## 12. 认证与会话改造

权限系统实施前必须完成以下安全前置工作：

1. 引入完整 `spring-boot-starter-security`，使用 JWT 过滤器建立 `SecurityContext`。
2. 登录密码改为 BCrypt 哈希校验，禁止继续明文比较。
3. JWT subject 改为稳定的 `userId`，不再使用可能变化的学号作为主身份。
4. JWT 至少包含 `sessionId`、`tokenVersion`、签发时间和过期时间。
5. 用户禁用、退出全部设备、密码修改时递增 `tokenVersion` 或撤销会话。
6. JWT 不写入完整角色和资源权限，避免撤权后旧令牌继续携带权限。
7. 数据库、Redis、JWT 密钥改用环境变量或外部配置，并轮换仓库中已经暴露的凭据。
8. 统一异常语义：未认证返回 401，已认证但无权返回 403，资源不可见场景可按接口策略统一返回 404 以减少枚举攻击。

## 13. 分享与外部协作流程

```mermaid
sequenceDiagram
    participant A as 分享者
    participant S as DocumentStore
    participant E as 外部协作者
    A->>S: 创建受邀资源、关系和有效期
    S-->>A: 返回一次性邀请链接
    E->>S: 打开链接
    S-->>E: 要求注册或登录
    E->>S: 登录后认领邀请
    S->>S: 校验令牌、目标邮箱、有效期和次数
    S->>S: 事务内创建 USER 资源关系并增加认领次数
    S-->>E: 返回资源入口
```

规则：

- 链接本身不等同于登录态，不能直接读取文档内容。
- 指定邮箱的邀请只能由相同且已验证的邮箱认领。
- 邀请权限不能超过邀请者自身可授予的权限。
- 普通 `EDITOR` 默认不能继续分享；`OWNER` 和 `MANAGER` 可以分享。
- 撤销邀请只阻止后续认领；是否同时撤销已产生关系由接口显式选择。
- 外部授权必须设置到期时间，第一版最长不超过 90 天。

## 14. 缓存与一致性

MySQL 是授权事实来源，Redis 只缓存决策或授权路径。

建议缓存键：

```text
authz:{userId}:{resourceId}:{action}:{resourceVersion}:{permissionVersion}
```

其中 `permissionVersion` 由社团维度维护。角色、成员关系、资源关系、继承模式发生变化时：

1. 在数据库事务中完成权限事实修改。
2. 递增对应社团的 `permissionVersion`。
3. 事务提交后删除相关热点键；版本变化保证旧键即使未删除也不会命中。

第一版可以先不缓存单资源权限，只缓存用户的社团角色和部门集合。确认数据库查询成为瓶颈后，再增加决策缓存，避免过早引入一致性问题。

## 15. 审计要求

必须记录：

- 登录成功、失败、锁定和会话撤销。
- 创建、修改、撤销资源授权。
- 创建、认领、过期和撤销邀请。
- 下载、永久删除、恢复和移动资源。
- 管理员、指导老师和部门负责人执行的治理操作。
- 所有 403 拒绝及其稳定原因码。

审计日志只追加，不提供普通业务删除接口。审计详情不得记录密码、JWT、邀请原始令牌或文档正文。

## 16. 接口边界

第一版建议提供以下授权相关接口：

```text
GET    /resources/{id}/permissions/me
GET    /resources/{id}/relations
POST   /resources/{id}/relations
DELETE /resources/{id}/relations/{relationId}
PUT    /resources/{id}/inheritance-mode
POST   /resources/{id}/share-invitations
POST   /share-invitations/{token}/claim
DELETE /share-invitations/{id}
GET    /audit-events
```

业务接口不信任客户端传来的 `ownerId`、`organizationId` 或“我是管理员”等字段，所有主体信息从认证上下文和服务端资源记录推导。

## 17. 错误处理

授权服务使用稳定原因码，禁止依赖错误消息文本做业务判断：

```text
AUTHENTICATION_REQUIRED
ACCOUNT_DISABLED
MEMBERSHIP_INACTIVE
RESOURCE_NOT_FOUND
RESOURCE_TRASHED
RELATION_EXPIRED
INVITATION_INVALID
INVITATION_EXPIRED
INSUFFICIENT_PERMISSION
PERSONAL_SPACE_PROTECTED
CROSS_ORGANIZATION_OPERATION
```

服务端记录完整原因，客户端只得到必要信息。对于无权获知其存在的资源，API 返回统一的 404 视图；对用户已知但操作不允许的资源返回 403。

## 18. 实施阶段

### 18.1 预计修改范围

现有文件的主要调整范围：

```text
pom.xml
src/main/java/com/feng/documentstore/config/SecurityConfig.java
src/main/java/com/feng/documentstore/interceptor/JwtInterceptor.java
src/main/java/com/feng/documentstore/utils/JwtUtil.java
src/main/java/com/feng/documentstore/model/domain/User.java
src/main/java/com/feng/documentstore/service/impl/UserServiceImpl.java
src/main/resources/application.yaml
```

其中 `JwtInterceptor` 计划由 Spring Security JWT Filter 替代，不继续承担资源授权职责。

新增代码主要位于以下边界：

```text
src/main/java/com/feng/documentstore/security/
src/main/java/com/feng/documentstore/identity/
src/main/java/com/feng/documentstore/organization/
src/main/java/com/feng/documentstore/resource/
src/main/java/com/feng/documentstore/authorization/
src/main/java/com/feng/documentstore/sharing/
src/main/java/com/feng/documentstore/audit/
src/main/resources/db/migration/
src/test/java/com/feng/documentstore/
```

数据库变更采用 Flyway 版本化迁移脚本管理。实施时引入与 Spring Boot 2.6.13 兼容的 Flyway 版本，所有新表、索引和数据迁移均通过 `src/main/resources/db/migration/` 落地，不再依赖手工建表。

### 18.2 阶段 0：安全基线

- BCrypt 密码迁移。
- Spring Security JWT 认证链。
- 用户 ID、账号状态、会话和令牌撤销。
- 凭据外置与轮换。
- 统一 401/403/404 处理。

### 18.3 阶段 1：组织与空间

- 社团、部门、成员和作用域角色。
- 个人、部门和社团空间。
- 文件夹与资源树。
- 空间初始化时写入根节点关系。

### 18.4 阶段 2：核心授权

- 权限动作与关系映射。
- `AuthorizationService` 和权限解释结果。
- 直接关系、部门关系和组织关系。
- `INHERIT` 与 `RESTRICTED`。
- 单资源和列表查询鉴权。

### 18.5 阶段 3：分享与审计

- 内部成员分享。
- 注册后认领的外部邀请。
- 授权到期和撤销。
- 安全审计与管理员查询。

### 18.6 阶段 4：性能与增强

- 基于指标决定是否增加决策缓存。
- 批量鉴权和权限变更事件。
- 下载策略、密级等额外 ABAC 条件。
- 达到多服务或大规模关系图条件后评估 OpenFGA、SpiceDB 或 Casbin。

每个阶段独立验收，不在第一阶段同时实现在线协同编辑、全文搜索和复杂策略语言。

## 19. 测试策略

### 19.1 单元测试

- 每种资源关系对应的动作集合。
- 作用域角色不能跨社团或跨部门生效。
- `INHERIT` 向父级传播，`RESTRICTED` 正确截断。
- 授权过期、账号禁用和成员退出后拒绝访问。
- 多条授权路径取权限并集。
- 个人私密空间不被治理角色自动穿透。

### 19.2 集成测试

- JWT 身份进入 `SecurityContext` 后完成端到端鉴权。
- 创建、撤销关系后权限立即变化。
- 文件夹移动后按新父级重新计算权限。
- 外部用户注册并认领邀请后获得且仅获得指定资源权限。
- 并发认领不会超过 `max_claims`。
- 列表查询不会返回无权资源，详情接口不能通过猜测 ID 越权。

### 19.3 必测场景矩阵

| 场景 | 期望结果 |
| --- | --- |
| 张三私密文档只分享给李四 | 张三可管理，李四按关系访问，其他成员不可见 |
| 技术部获得文件夹 `EDITOR` | 有效技术部成员可编辑继承权限的子资源 |
| 子文档设为 `RESTRICTED` | 部门权限不再继承，只有直接授权者可访问 |
| 宣传部负责人访问技术部空间 | 无额外授权时拒绝 |
| 指导老师管理部门文档 | 允许并记录治理来源 |
| 指导老师读取个人私密文档 | 无直接授权时拒绝 |
| 外部协作者持有邀请链接但未登录 | 只能进入登录或注册流程，不能读取内容 |
| 外部授权到期 | 下一次请求立即拒绝 |
| 用户退出社团 | 组织和部门授权立即失效，团队个人关系撤销，个人空间进入 30 天只读导出期 |

## 20. 主要风险与控制措施

| 风险 | 控制措施 |
| --- | --- |
| 权限规则散落在业务代码 | 所有决策集中到 `AuthorizationService` |
| JWT 中权限过期 | JWT 不携带资源权限，使用会话版本支持撤销 |
| 文件夹继承产生意外公开 | 支持 `RESTRICTED`，移动导致扩权时二次确认 |
| 管理角色穿透个人隐私 | 按空间类型限制治理角色，个人私密资源需直接授权 |
| 列表接口发生水平越权 | 查询阶段限制候选集，详情阶段再次鉴权 |
| Redis 缓存保留旧权限 | MySQL 为事实来源，使用权限版本和短 TTL |
| 分享链接泄漏 | 令牌哈希、登录认领、有效期、次数和目标邮箱限制 |
| 多态授权关系脏数据 | 所有写入通过领域服务校验，定期完整性巡检 |
| 权限模型过早复杂化 | 第一版无显式拒绝、无策略 DSL、无外部引擎 |

## 21. 第一版验收标准

1. 任意受保护接口均能区分未认证、无权限和资源不存在。
2. 普通成员可以对单个资源授予和撤销查看、评论或编辑关系。
3. 部门和社团主体可以获得文件夹权限并向下继承。
4. 私密资源可以截断继承且不存在管理员意外穿透个人空间的问题。
5. 外部协作者必须注册登录并认领邀请，授权可到期和撤销。
6. 角色、成员或资源关系变化后，新权限在一次请求周期内生效。
7. 权限拒绝可以返回稳定原因码，管理端可以查询关键审计事件。
8. 自动化测试覆盖作用域、继承、撤权、外部邀请和水平越权场景。

## 22. 后续演进条件

满足以下任一条件时，再评估外部授权引擎：

- DocumentStore 拆分为多个需要共享权限的服务。
- 资源关系达到当前 MySQL 闭包表查询和缓存方案的性能边界。
- 多个产品需要复用同一组织和资源关系图。
- 策略必须由非开发人员动态发布、版本化、灰度和回滚。

迁移前保持 `AuthorizationService` 接口稳定，把 MySQL 关系查询视为可替换实现，从而避免业务层依赖具体引擎。
