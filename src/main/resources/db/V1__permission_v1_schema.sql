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
