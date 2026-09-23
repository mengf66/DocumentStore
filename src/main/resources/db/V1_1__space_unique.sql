-- One space per identity: (organization_id, type, owner_user_id, department_id).
-- Sentinel 0 = field not applicable (PERSONAL uses owner only; CLUB uses neither; DEPARTMENT uses dept only).
-- MySQL treats NULL as distinct in UNIQUE, so normalize NULL -> 0 before adding the key.

UPDATE `space`
  SET `owner_user_id` = 0
  WHERE `owner_user_id` IS NULL;

UPDATE `space`
  SET `department_id` = 0
  WHERE `department_id` IS NULL;

-- Drop legacy non-unique index if present (re-created after unique if needed)
-- Keep idx_org_type; uk_space_identity also covers org+type prefix lookups in practice.

ALTER TABLE `space`
  MODIFY COLUMN `owner_user_id` BIGINT NOT NULL DEFAULT 0,
  MODIFY COLUMN `department_id` BIGINT NOT NULL DEFAULT 0;

-- Idempotent unique index: only add if missing
DROP PROCEDURE IF EXISTS `sp_permission_v1_space_uk`;
DELIMITER $$
CREATE PROCEDURE `sp_permission_v1_space_uk`()
BEGIN
  DECLARE v_cnt INT DEFAULT 0;
  SELECT COUNT(*) INTO v_cnt
    FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'space'
     AND INDEX_NAME = 'uk_space_identity';
  IF v_cnt = 0 THEN
    ALTER TABLE `space`
      ADD UNIQUE KEY `uk_space_identity` (`organization_id`, `type`, `owner_user_id`, `department_id`);
  END IF;
END$$
DELIMITER ;
CALL `sp_permission_v1_space_uk`();
DROP PROCEDURE IF EXISTS `sp_permission_v1_space_uk`;
