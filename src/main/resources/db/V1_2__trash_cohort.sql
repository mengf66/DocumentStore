-- Distinguish independent trash operations. deleted_at is DATETIME (second precision)
-- and cannot be the cohort key. NULL cohort on legacy rows matches only that node.

DROP PROCEDURE IF EXISTS `sp_permission_v1_trash_cohort`;
DELIMITER $$
CREATE PROCEDURE `sp_permission_v1_trash_cohort`()
BEGIN
  DECLARE v_cnt INT DEFAULT 0;
  SELECT COUNT(*) INTO v_cnt
    FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'resource_node'
     AND COLUMN_NAME = 'trash_cohort';
  IF v_cnt = 0 THEN
    ALTER TABLE `resource_node`
      ADD COLUMN `trash_cohort` VARCHAR(64) NULL AFTER `deleted_at`;
  END IF;
END$$
DELIMITER ;
CALL `sp_permission_v1_trash_cohort`();
DROP PROCEDURE IF EXISTS `sp_permission_v1_trash_cohort`;
