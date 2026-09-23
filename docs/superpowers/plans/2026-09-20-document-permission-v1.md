# DocumentStore 权限与分享 V1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在 DocumentStore 单体应用内落地「个人 + 部门 + 社团」空间权限、回收站、点名分享与双分享链接（L1 免登只读 / L2 登录认领），不做独立授权平台。

**Architecture:** JWT 只证明身份（`userId` + `tokenVersion`）；业务服务在读写资源前调用应用内 `AuthorizationService.check`；组织关系与资源关系存在 MySQL；分享链接令牌只存哈希；L1 走独立公开接口，不经 JWT 拦截器。

**Tech Stack:** Java 8、Spring Boot 2.6.13、MyBatis-Plus 3.4.0、MySQL、Redis、JJWT 0.11.5、spring-security-crypto（BCrypt）、JUnit 5（spring-boot-starter-test）

**Spec:** `docs/superpowers/specs/2026-09-20-document-permission-v1-design.md`

## Global Constraints

- 不引入 OpenFGA / Casbin / 独立 authz 服务 / `docs/authz-platform` 方案。
- 第一版角色仅 `CLUB_ADMIN`、`DEPARTMENT_LEADER`。
- 部门空间根、社团空间根默认 **VIEWER**；个人空间所有者 **OWNER**。
- 团队空间新建资源：创建者得该节点 **EDITOR**，资源归属仍是团队。
- 管理员/负责人默认不能 READ 他人个人空间未分享内容。
- 删除走回收站（TRASHED → RESTORE → PURGE）。
- L1 链接仅 READ；L2 任意已注册用户可认领，不自动入社。
- MyBatis-Plus 当前 `map-underscore-to-camel-case: false`，实体字段必须显式 `@TableField("snake_name")`（与现有 `User` 一致）。
- 响应继续用 `com.baomidou.mybatisplus.extension.api.R`；错误码扩展现有 `ErrorCode`。
- 密钥与 DB 密码外置可后续做；本计划实现功能时不把新密钥写死进仓库明文以外的额外泄露面；JWT secret 继续读配置。
- 测试优先纯 JUnit 单测（不强制起 MySQL）；需要 Spring 的用 `@SpringBootTest` 仅在本机有库时跑，或用 mock Mapper。
- 提交信息用英文 conventional commits；用户未要求时不要 `git push`。

---

## File Structure (target)

```text
src/main/resources/db/
  V1__permission_v1_schema.sql          # 建表 + user 列变更说明

src/main/java/com/feng/documentstore/
  common/
    ErrorCode.java                      # 扩展 FORBIDDEN / NOT_FOUND / ...
    AuthzConstants.java                 # 动作、关系、状态字符串常量
  enums/
    SpaceType.java
    ResourceType.java
    ResourceStatus.java
    InheritanceMode.java
    RelationType.java                   # OWNER/EDITOR/VIEWER
    SubjectType.java
    RoleCode.java
    ScopeType.java
    ShareLinkType.java
    AccountStatus.java
  model/domain/
    User.java                           # +status +tokenVersion；password 语义改为哈希
    Organization.java
    OrganizationMember.java
    Department.java
    DepartmentMember.java
    RoleAssignment.java
    Space.java
    ResourceNode.java
    ResourceClosure.java
    ResourceRelation.java
    ShareLink.java
    AuditEvent.java
  model/request/ ...                    # 各 API 请求体
  model/response/
    SafetyUser.java                     # 已有 + token 保持
    AuthorizationDecisionVO.java
  mapper/                               # 各表 Mapper
  service/
    AuthorizationService.java
    OrganizationService.java
    SpaceService.java
    ResourceService.java
    ShareLinkService.java
    UserService.java                    # 已有
    impl/...
  controller/
    UserController.java                 # 登录改造；我的社团列表
    OrganizationController.java
    ResourceController.java
    ShareLinkController.java            # 含公开 L1 访问
  interceptor/JwtInterceptor.java       # userId + tokenVersion；放行公开分享路径
  utils/JwtUtil.java                    # subject=userId，claim tokenVersion
  exception/BusinessException.java      # 可选统一业务异常
  exception/GlobalExceptionHandler.java
```

---

## Phase 1 — 登录加固 + 组织骨架

### Task 1: 数据库脚本与 User 字段扩展

**Files:**
- Create: `src/main/resources/db/V1__permission_v1_schema.sql`
- Modify: `src/main/java/com/feng/documentstore/model/domain/User.java`
- Modify: `src/main/java/com/feng/documentstore/common/ErrorCode.java`
- Create: `src/main/java/com/feng/documentstore/common/AuthzConstants.java`
- Create: `src/main/java/com/feng/documentstore/enums/AccountStatus.java`

**Interfaces:**
- Produces: `User.status` (`ACTIVE`/`LOCKED`/`DISABLED`), `User.tokenVersion` (int, default 0)；SQL 中全部权限相关表

- [ ] **Step 1: 写 SQL 脚本**

在 `V1__permission_v1_schema.sql` 写入（按环境执行，不强制 Flyway）：

```sql
-- user 扩展（已有表则 ALTER；注意备份）
ALTER TABLE `user`
  ADD COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' AFTER `password`,
  ADD COLUMN `token_version` INT NOT NULL DEFAULT 0 AFTER `status`;

CREATE TABLE IF NOT EXISTS `organization` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `name` VARCHAR(128) NOT NULL,
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS `organization_member` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `organization_id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `joined_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `left_at` DATETIME NULL,
  UNIQUE KEY `uk_org_user` (`organization_id`, `user_id`),
  KEY `idx_user` (`user_id`)
);

CREATE TABLE IF NOT EXISTS `department` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `organization_id` BIGINT NOT NULL,
  `parent_id` BIGINT NULL,
  `name` VARCHAR(128) NOT NULL,
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY `idx_org` (`organization_id`)
);

CREATE TABLE IF NOT EXISTS `department_member` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `department_id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `joined_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `left_at` DATETIME NULL,
  UNIQUE KEY `uk_dept_user` (`department_id`, `user_id`),
  KEY `idx_user` (`user_id`)
);

CREATE TABLE IF NOT EXISTS `role_assignment` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `role_code` VARCHAR(64) NOT NULL,
  `scope_type` VARCHAR(32) NOT NULL,
  `scope_id` BIGINT NOT NULL,
  `granted_by` BIGINT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY `uk_role` (`user_id`, `role_code`, `scope_type`, `scope_id`)
);

CREATE TABLE IF NOT EXISTS `space` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `organization_id` BIGINT NOT NULL,
  `type` VARCHAR(32) NOT NULL,
  `owner_user_id` BIGINT NULL,
  `department_id` BIGINT NULL,
  `root_resource_id` BIGINT NULL,
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY `idx_org_type` (`organization_id`, `type`)
);

CREATE TABLE IF NOT EXISTS `resource_node` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `organization_id` BIGINT NOT NULL,
  `space_id` BIGINT NOT NULL,
  `parent_id` BIGINT NULL,
  `type` VARCHAR(32) NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `created_by` BIGINT NOT NULL,
  `inheritance_mode` VARCHAR(32) NOT NULL DEFAULT 'INHERIT',
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `version` BIGINT NOT NULL DEFAULT 0,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted_at` DATETIME NULL,
  KEY `idx_space_parent` (`space_id`, `parent_id`),
  KEY `idx_org` (`organization_id`)
);

CREATE TABLE IF NOT EXISTS `resource_closure` (
  `ancestor_id` BIGINT NOT NULL,
  `descendant_id` BIGINT NOT NULL,
  `depth` INT NOT NULL,
  PRIMARY KEY (`ancestor_id`, `descendant_id`),
  KEY `idx_desc` (`descendant_id`, `depth`)
);

CREATE TABLE IF NOT EXISTS `resource_relation` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `organization_id` BIGINT NOT NULL,
  `resource_id` BIGINT NOT NULL,
  `subject_type` VARCHAR(32) NOT NULL,
  `subject_id` BIGINT NOT NULL,
  `relation` VARCHAR(32) NOT NULL,
  `expires_at` DATETIME NULL,
  `granted_by` BIGINT NULL,
  `grant_source` VARCHAR(64) NULL,
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `revoked_at` DATETIME NULL,
  UNIQUE KEY `uk_rel` (`resource_id`, `subject_type`, `subject_id`),
  KEY `idx_subject` (`subject_type`, `subject_id`, `status`)
);

CREATE TABLE IF NOT EXISTS `share_link` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `organization_id` BIGINT NOT NULL,
  `resource_id` BIGINT NOT NULL,
  `link_type` VARCHAR(32) NOT NULL,
  `token_hash` VARCHAR(128) NOT NULL,
  `relation` VARCHAR(32) NOT NULL DEFAULT 'VIEWER',
  `expires_at` DATETIME NULL,
  `max_claims` INT NULL,
  `claimed_count` INT NOT NULL DEFAULT 0,
  `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  `created_by` BIGINT NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY `uk_token_hash` (`token_hash`),
  KEY `idx_resource` (`resource_id`)
);

CREATE TABLE IF NOT EXISTS `audit_event` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `organization_id` BIGINT NULL,
  `actor_user_id` BIGINT NULL,
  `action` VARCHAR(64) NOT NULL,
  `resource_id` BIGINT NULL,
  `target_type` VARCHAR(64) NULL,
  `target_id` BIGINT NULL,
  `result` VARCHAR(32) NOT NULL,
  `reason_code` VARCHAR(64) NULL,
  `ip` VARCHAR(64) NULL,
  `detail_json` TEXT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY `idx_org_time` (`organization_id`, `created_at`)
);
```

- [ ] **Step 2: 扩展 User 实体与枚举**

`AccountStatus`: `ACTIVE`, `LOCKED`, `DISABLED`。

`User` 增加：

```java
@TableField("status")
private String status;

@TableField("token_version")
private Integer tokenVersion;
```

- [ ] **Step 3: 扩展 ErrorCode**

增加至少：

```java
FORBIDDEN(4030, "无权限", "无权限"),
NOT_FOUND(4040, "资源不存在", "资源不存在"),
UNAUTHORIZED(4010, "未认证", "未认证"),
CONFLICT(4090, "状态冲突", "状态冲突"),
GONE(4100, "已失效", "链接或资源已失效");
```

- [ ] **Step 4: AuthzConstants**

定义字符串常量：`ACTION_READ/EDIT/CREATE_CHILD/SHARE/DELETE/RESTORE/PURGE`，`REL_OWNER/EDITOR/VIEWER`，`STATUS_ACTIVE/TRASHED/PURGED`，`INHERIT/RESTRICTED`，`LINK_PUBLIC_VIEW/CLAIM_VIEW/CLAIM_EDIT` 等，与 spec 一致。

- [ ] **Step 5: 本地执行 SQL（有库时）并 commit**

```bash
# 在 document_store 库执行脚本后
git add src/main/resources/db src/main/java/com/feng/documentstore/model/domain/User.java \
  src/main/java/com/feng/documentstore/common src/main/java/com/feng/documentstore/enums/AccountStatus.java
git commit -m "chore: add permission v1 schema and user status fields"
```

---

### Task 2: JWT 改为 userId + tokenVersion；登录 BCrypt

**Files:**
- Modify: `src/main/java/com/feng/documentstore/utils/JwtUtil.java`
- Modify: `src/main/java/com/feng/documentstore/interceptor/JwtInterceptor.java`
- Modify: `src/main/java/com/feng/documentstore/service/impl/UserServiceImpl.java`
- Modify: `src/main/java/com/feng/documentstore/service/UserService.java`
- Modify: `src/main/java/com/feng/documentstore/config/WebMvcConfig.java`（本任务可只动拦截器；公开路径 Task 10 再扩）
- Test: `src/test/java/com/feng/documentstore/utils/JwtUtilTest.java`
- Test: `src/test/java/com/feng/documentstore/service/UserLoginPasswordTest.java`

**Interfaces:**
- Produces:
  - `JwtUtil.generateToken(Long userId, int tokenVersion)`
  - `JwtUtil.getUserId(String token): Long`
  - `JwtUtil.getTokenVersion(String token): int`
  - `JwtInterceptor` 设置 `request.setAttribute("userId", Long)`；校验 DB 中 `tokenVersion` 一致
  - `UserService.login` 使用 `passwordEncoder.matches`

- [ ] **Step 1: 写 JwtUtil 失败单测（期望新 API）**

```java
@Test
void generateAndParse_userIdAndVersion() {
    JwtUtil util = new JwtUtil();
    // 通过 ReflectionTestUtils 注入 secret 与 expiration
    String token = util.generateToken(42L, 3);
    assertEquals(42L, util.getUserId(token));
    assertEquals(3, util.getTokenVersion(token));
    assertTrue(util.validateToken(token));
}
```

- [ ] **Step 2: 实现 JwtUtil**

```java
public String generateToken(Long userId, int tokenVersion) {
    return Jwts.builder()
        .setSubject(String.valueOf(userId))
        .claim("tv", tokenVersion)
        .setIssuedAt(new Date())
        .setExpiration(new Date(System.currentTimeMillis() + expirationTime))
        .signWith(SignatureAlgorithm.HS256, secretKey)
        .compact();
}
public Long getUserId(String token) { /* parse subject */ }
public int getTokenVersion(String token) { /* claim tv */ }
```

删除或废弃以学号为 subject 的旧 `generateToken(String)`。

- [ ] **Step 3: 改造登录**

在 `UserServiceImpl.login`：

1. 查用户后若 `status` 非 `ACTIVE` → 失败（可复用 FORBIDDEN 或新增 USER_DISABLED）。
2. 密码：`passwordEncoder.matches(password, user.getPassword())`。  
   - 兼容迁移：若库中仍是明文，可临时 `matches` 失败后再 `equals` 明文，成功则写回 BCrypt 哈希（一次性升级）。计划要求实现该升级分支，避免全员无法登录。
3. `jwtUtil.generateToken(user.getId(), user.getTokenVersion() == null ? 0 : user.getTokenVersion())`。
4. 请求属性不再依赖学号作为权限主键。

- [ ] **Step 4: JwtInterceptor**

```java
if (!jwtUtil.validateToken(token)) { 401; return false; }
Long userId = jwtUtil.getUserId(token);
int tv = jwtUtil.getTokenVersion(token);
User user = userMapper.selectById(userId);
if (user == null || !"ACTIVE".equals(user.getStatus())
    || user.getTokenVersion() == null || user.getTokenVersion() != tv) {
  401; return false;
}
request.setAttribute("userId", userId);
return true;
```

注入 `UserMapper`（或 `UserService`）。

- [ ] **Step 5: 跑单测**

```bash
cd /mnt/d/code/java/DocumentStore && mvn -q -Dtest=JwtUtilTest,UserLoginPasswordTest test
```

Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/feng/documentstore/utils/JwtUtil.java \
  src/main/java/com/feng/documentstore/interceptor/JwtInterceptor.java \
  src/main/java/com/feng/documentstore/service src/test/java
git commit -m "feat: jwt userId tokenVersion and bcrypt login"
```

---

### Task 3: 组织领域模型 + Mapper

**Files:**
- Create: enums `SpaceType` 等可在本任务先建组织相关：`RoleCode`, `ScopeType`, 成员状态常量
- Create: domain `Organization`, `OrganizationMember`, `Department`, `DepartmentMember`, `RoleAssignment`
- Create: 对应 `mapper/*Mapper.java`（`BaseMapper`）
- Create: `service/OrganizationService.java` + `impl/OrganizationServiceImpl.java`

**Interfaces:**
- Produces:
  - `Long createOrganization(String name, Long creatorUserId)`
  - `void addMember(Long orgId, Long userId, Long operatorId)`
  - `void removeMember(Long orgId, Long userId, Long operatorId)`
  - `Long createDepartment(Long orgId, String name, Long parentId, Long operatorId)`
  - `void addDepartmentMember(Long deptId, Long userId, Long operatorId)`
  - `void assignRole(Long userId, String roleCode, String scopeType, Long scopeId, Long operatorId)`
  - `List<Organization> listMyOrganizations(Long userId)`
  - `boolean isActiveOrgMember(Long orgId, Long userId)`
  - `boolean hasRole(Long userId, String roleCode, String scopeType, Long scopeId)`
  - `List<Long> listActiveDepartmentIds(Long orgId, Long userId)`

- [ ] **Step 1: 实体与 Mapper**  
  全部字段 `@TableField` 显式蛇形列名；时间字段 `Date`。

- [ ] **Step 2: OrganizationServiceImpl 规则**
  - `createOrganization`：插入 org；创建者 `organization_member ACTIVE`；`role_assignment` `CLUB_ADMIN` + `ORGANIZATION` + orgId；**不**在本任务创建 space（Task 5）。
  - `addMember`：仅 `CLUB_ADMIN` 可操作（用 hasRole）；upsert 成员 ACTIVE。
  - `createDepartment`：校验 org；仅管理员；parent 同 org。
  - `addDepartmentMember`：管理员或该部门 `DEPARTMENT_LEADER`。
  - `assignRole`：校验 role 与 scope 组合（`CLUB_ADMIN` 只能 ORGANIZATION；`DEPARTMENT_LEADER` 只能 DEPARTMENT）；仅 `CLUB_ADMIN` 可授 `CLUB_ADMIN`；授部门负责人需管理员或已是该部负责人策略：第一版仅 `CLUB_ADMIN` 可 assign 任何角色。

- [ ] **Step 3: 单测用 Mockito mock Mapper**  
  覆盖：非管理员 addMember 抛业务异常；管理员成功。

- [ ] **Step 4: Commit**  
  `feat: organization department and role services`

---

### Task 4: 组织 HTTP API + 当前社团

**Files:**
- Create: `controller/OrganizationController.java`
- Create: request DTOs：`CreateOrgRequest`, `AddMemberRequest`, `CreateDeptRequest`, `AssignRoleRequest`
- Modify: `UserController` 或 OrgController 增加 `GET /org/mine`
- Create: 小工具 `RequestAuth`：`Long userId(HttpServletRequest req)`

**Interfaces:**
- HTTP（均需 JWT，除已有 login）：
  - `POST /org` body `{name}` → 创建社团
  - `GET /org/mine` → 我加入的社团列表
  - `POST /org/{orgId}/members` `{userId}`
  - `DELETE /org/{orgId}/members/{userId}`
  - `POST /org/{orgId}/departments` `{name, parentId?}`
  - `POST /org/{orgId}/departments/{deptId}/members` `{userId}`
  - `POST /org/{orgId}/roles` `{userId, roleCode, scopeType, scopeId}`
- 写操作 Header 或 query 不强制 organizationId（路径已有 orgId）

- [ ] **Step 1: Controller 调 OrganizationService，失败返回 `R.failed(ErrorCode.FORBIDDEN)` 等**

- [ ] **Step 2: 手工或 MockMvc 冒烟（可选）**

- [ ] **Step 3: Commit**  
  `feat: organization management APIs`

**Phase 1 验收：** 登录成功拿到 token；创建社团；拉成员；建部门；指定部门负责人；`GET /org/mine` 可见。

---

## Phase 2 — 空间、资源树、鉴权、回收站

### Task 5: Space 初始化

**Files:**
- Create: `Space`, `ResourceNode`, `ResourceClosure`, `ResourceRelation` domain + mappers
- Create: `SpaceService` + impl
- Modify: `OrganizationServiceImpl.createOrganization` 末尾调用 space 初始化
- Modify: `OrganizationServiceImpl.createDepartment` 末尾初始化部门空间
- Modify: 成员加入社团时确保个人空间（`ensurePersonalSpace(orgId, userId)`）

**Interfaces:**
- Produces:
  - `void ensurePersonalSpace(Long orgId, Long userId)`
  - `void ensureClubSpace(Long orgId)`
  - `void ensureDepartmentSpace(Long orgId, Long departmentId)`
  - 每个 ensure：若已存在则 no-op；否则插入 `space` + root `resource_node` (type `SPACE_ROOT`) + closure 自环 depth0 + 默认 `resource_relation`：
    - PERSONAL: subject USER owner → OWNER
    - DEPARTMENT: subject DEPARTMENT → VIEWER
    - CLUB: subject ORGANIZATION → VIEWER

- [ ] **Step 1: 实现 closure 写入**  
  新节点：对每个祖先插入 (ancestor, newId, depth)，含 (self, self, 0)。

- [ ] **Step 2: 单测 ensure 幂等（mock）**

- [ ] **Step 3: Commit**  
  `feat: space bootstrap with default relations`

---

### Task 6: AuthorizationService.check

**Files:**
- Create: `model/response/AuthorizationDecision.java`（allowed, reasonCode, matchedSource, matchedRelation）
- Create: `service/AuthorizationService.java` + `impl/AuthorizationServiceImpl.java`
- Test: `AuthorizationServiceTest.java`（纯单元，mock 依赖）

**Interfaces:**
- Produces:
  ```java
  AuthorizationDecision check(Long userId, Long organizationId, Long resourceId, String action);
  boolean can(Long userId, Long organizationId, Long resourceId, String action); // 包装
  ```
- Consumes: UserMapper, ResourceNodeMapper, ResourceClosureMapper, ResourceRelationMapper, OrganizationService（成员/角色/部门列表）

- [ ] **Step 1: 写失败单测骨架**  
  用例：
  1. 非成员 + 无直接关系 → deny  
  2. 个人 OWNER → allow READ/EDIT/SHARE/DELETE  
  3. 部门 VIEWER 关系 → allow READ deny EDIT  
  4. 子节点 INHERIT 父 EDITOR → allow EDIT  
  5. 子节点 RESTRICTED 无直接关系 → deny（即使父有）  
  6. CLUB_ADMIN 对部门空间资源 allow SHARE；对他人个人空间无分享 deny READ  
  7. TRASHED 资源 deny 普通 READ（或仅允许 RESTORE 路径上的读，按实现：列表回收站用专门 API）

- [ ] **Step 2: 实现决策顺序（严格按 spec §6.1）**

关系档位包含动作映射表：

```text
VIEWER  -> READ
EDITOR  -> READ, EDIT, CREATE_CHILD
OWNER   -> READ, EDIT, CREATE_CHILD, SHARE, DELETE, RESTORE, PURGE
```

治理角色：
- `CLUB_ADMIN` + 资源 space type in (CLUB, DEPARTMENT) → 视为具备 SHARE/DELETE/RESTORE 及 READ/EDIT/CREATE_CHILD（团队治理）；个人空间仅当自己是 owner 或有直接关系。
- `DEPARTMENT_LEADER` + 资源属于其部门 space → 同上但不可 PURGE（PURGE 仅 OWNER 个人或 CLUB_ADMIN 团队）。

- [ ] **Step 3: 测试 PASS + Commit**  
  `feat: authorization service check engine`

---

### Task 7: ResourceService 树 CRUD + 回收站

**Files:**
- Create: `ResourceService` + impl
- Create: `ResourceController`
- Requests: `CreateResourceRequest(name, type, parentId, inheritanceMode?)`, `RenameRequest`, `MoveRequest`

**Interfaces:**
- Header: `X-Organization-Id: {orgId}` 所有资源 API 必填（或 query `organizationId`，二选一写死 **Header `X-Organization-Id`**）
- `POST /resources` 在 parent 下创建 FOLDER/DOCUMENT（先 check CREATE_CHILD on parent）
- `GET /resources/{id}` check READ
- `GET /resources/{id}/children` check READ on parent，只返回 ACTIVE
- `PATCH /resources/{id}` 改名 check EDIT
- `POST /resources/{id}/trash` check DELETE → status TRASHED，级联子孙 TRASHED
- `POST /resources/{id}/restore` check RESTORE → ACTIVE；父若不可用则挂到 space root
- `DELETE /resources/{id}/purge` check PURGE → PURGED（或物理删 + 清 closure/relation）
- 创建时：写 node、维护 closure、创建者 USER+EDITOR 关系（团队空间）；个人空间根已有 OWNER

- [ ] **Step 1: 实现级联 trash**  
  用 closure `ancestor_id = id` 更新所有 descendant status。

- [ ] **Step 2: 深度限制 32**  
  创建/移动时检查 depth。

- [ ] **Step 3: 单测 trash/restore 权限与状态**

- [ ] **Step 4: Commit**  
  `feat: resource tree and recycle bin`

**Phase 2 验收：** 故事 B/C/D/E（部门只读、社团只读、继承、回收站）。

---

## Phase 3 — 点名分享 + 双链接 + 轻量审计

### Task 8: 点名分享 API

**Files:**
- Extend: `AuthorizationService` 或 `ResourceService.share(...)`
- Modify: `ResourceController`
- Create: `ShareRequest(userId, relation)` // VIEWER/EDITOR/OWNER

**Interfaces:**
- `POST /resources/{id}/acl` check SHARE → upsert `resource_relation` USER
- `DELETE /resources/{id}/acl/{userId}` 撤销
- `GET /resources/{id}/acl` 列表（需 SHARE 或 OWNER 或治理角色）

- [ ] **Step 1: 实现 + 单测 分享后被分享人 READ**

- [ ] **Step 2: Commit**  
  `feat: direct user ACL sharing`

---

### Task 9: ShareLinkService L1 + L2

**Files:**
- Create: `ShareLink` domain + mapper + `ShareLinkService`
- Create: `ShareLinkController`
- Modify: `WebMvcConfig` 放行：
  - `/share/public/**`
  - 可选 `/share/claim/**` 中“预览元数据”若需未登录，否则 claim 需登录

**Interfaces:**
- `POST /resources/{id}/share-links` body `{linkType: PUBLIC_VIEW|CLAIM_VIEW|CLAIM_EDIT, expiresAt?, maxClaims?}`  
  → 返回 **明文 token 一次** + link id；库中只存 SHA-256 hex
- `POST /resources/{id}/share-links/{linkId}/revoke` 作废
- `GET /share/public/{token}` **无 JWT**：校验 L1，返回资源只读 DTO（id, name, type, contentPlaceholder）
- `POST /share/claim/{token}` **需 JWT**：L2 认领，写 USER relation，claimed_count++
- token 生成：`UUID` + 足够随机；hash = sha256(token)

- [ ] **Step 1: 单测**  
  - L1 过期 deny  
  - L1 成功 READ  
  - L2 未登录由拦截器 401  
  - L2 认领后 check READ true，用户未入 org 仍可读该资源（check 顺序：直接 USER 关系应在成员校验之前或对有直接关系跳过“必须成员”）  

**重要实现细节（与 spec 对齐）：**  
`check` 第 3 步改为：若存在有效直接 USER 关系，允许继续；否则必须是在籍成员才能用部门/社团/治理路径。这样 L2 校外用户可访问单篇。

- [ ] **Step 2: 调整 AuthorizationService 成员门闸 + 回归 Task 6 测试**

- [ ] **Step 3: Commit**  
  `feat: public and claim share links`

---

### Task 10: 轻量审计 + 拦截器放行收尾

**Files:**
- Create: `AuditEvent` + mapper + `AuditService.record(...)`
- 在 AuthorizationService deny/allow 敏感操作、ShareLink 创建/访问、trash/purge 调用 record
- Modify: `WebMvcConfig` exclude：`/share/public/**`, `/user/login`, `/user/register`
- 静态页若需要可不动

- [ ] **Step 1: 异步或同步 insert audit_event（第一版同步即可）**

- [ ] **Step 2: Commit**  
  `feat: audit events for authz and sharing`

**Phase 3 验收：** 故事 A/F/G。

---

## Cross-cutting Task 11: 注册接口（支撑 L2 校外用户）

若尚无可用注册：

**Files:**
- Modify: `UserController` + `UserService.register(studentNumber|email, password, name)`
- 密码 BCrypt；status ACTIVE；tokenVersion 0
- 无社团也可注册（L2 场景）

- [ ] **Step 1: 实现最小注册**  
  学号或邮箱至少一种唯一；第一版保持学号字段，允许外部用虚拟学号或扩展 email 列。  
  **锁定：** 若 `user` 无 email 列，注册仍用 `student_number` 作为登录名（外部可用手机号/邮箱字符串存入该字段），避免本计划再改登录协议。文档在接口注释说明。

- [ ] **Step 2: Commit**  
  `feat: minimal user register for claim links`

---

## 手工验收清单（全部完成后）

- [ ] 登录 JWT 含 userId；改 token_version 后旧 token 失效  
- [ ] 用户加两社团并切换 `X-Organization-Id`  
- [ ] 部门成员默认可看部门文档、不可改；负责人开 EDITOR 关系后可改  
- [ ] 社团库默认只读  
- [ ] 私人文档管理员不能直接打开  
- [ ] 继承 / RESTRICTED  
- [ ] 删除→回收站→恢复→永久删  
- [ ] 点名分享  
- [ ] L1 无 token 浏览器/curl 可看  
- [ ] L2 注册用户认领后可看且未入社  

---

## Spec coverage 自检

| Spec 项 | Task |
| --- | --- |
| 方案 B 单体 AuthorizationService | 6 |
| 多社团 + 当前社团 | 4, 7 Header |
| 三空间默认 VIEWER/OWNER | 5 |
| 角色两枚 | 3 |
| 回收站 | 7 |
| 点名分享 | 8 |
| L1/L2 链接 | 9 |
| 管理员不进私人 | 6 治理规则 |
| L2 任意注册不入社 | 9 + check 门闸 |
| 审计轻量 | 10 |
| 登录 BCrypt + userId JWT | 2 |
| 不做 authz-platform | 全局约束 |

---

## 执行说明

按 Task 1 → 11 顺序实施；每 Task 结束提交。推荐 subagent-driven-development 逐任务实现并在任务间复审。
